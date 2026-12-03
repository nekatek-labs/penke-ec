package com.nekateklabs.penke.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nekateklabs.penke.api.BuildInfo;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Servidor MCP sobre stdio: JSON-RPC 2.0, un mensaje por línea. Implementa lo
 * que Penké necesita del protocolo (initialize, ping, tools, prompts y la
 * cancelación) sin dependencias nuevas: el resto del módulo ya trae Jackson.
 *
 * Cada petición corre en su propio hilo para que una firma esperando a la
 * persona no bloquee un ping ni un análisis; las respuestas se escriben de a una.
 */
public final class McpServer {

    static final List<String> VERSIONES = List.of("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05");
    static final String VERSION_PREFERIDA = "2025-06-18";

    static final int PARSE_ERROR = -32700;
    static final int INVALID_REQUEST = -32600;
    static final int METHOD_NOT_FOUND = -32601;
    static final int INVALID_PARAMS = -32602;
    static final int INTERNAL_ERROR = -32603;

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    private final ObjectMapper mapper = new ObjectMapper();
    private final Herramientas herramientas;
    private final ExecutorService hilos = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "penke-mcp");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, Future<?>> enCurso = new ConcurrentHashMap<>();
    private PrintStream salida;

    public McpServer(Herramientas herramientas) {
        this.herramientas = herramientas;
    }

    /** Atiende hasta que se cierra la entrada; espera a que terminen las peticiones en curso. */
    public void atender(InputStream in, OutputStream out) throws Exception {
        salida = new PrintStream(out, true, StandardCharsets.UTF_8);
        BufferedReader lector = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String linea;
        while ((linea = lector.readLine()) != null) {
            if (linea.isBlank()) continue;
            JsonNode msg;
            try {
                msg = mapper.readTree(linea);
            } catch (Exception e) {
                enviar(error(null, PARSE_ERROR, "JSON inválido"));
                continue;
            }
            if (msg.isArray()) {
                // Lotes (protocolo 2025-03-26): cada elemento por separado
                for (JsonNode m : msg) recibir(m);
            } else {
                recibir(msg);
            }
        }
        hilos.shutdown();
        hilos.awaitTermination(10, java.util.concurrent.TimeUnit.MINUTES);
    }

    private void recibir(JsonNode msg) {
        if (!msg.isObject() || !msg.has("method")) {
            // Respuestas a peticiones nuestras (no hacemos ninguna) o basura
            if (msg.has("id") && !msg.has("result") && !msg.has("error")) {
                enviar(error(msg.get("id"), INVALID_REQUEST, "Falta method"));
            }
            return;
        }
        String metodo = msg.path("method").asText();
        JsonNode params = msg.path("params");
        JsonNode id = msg.get("id");

        if (id == null || id.isNull()) {
            notificacion(metodo, params);
            return;
        }
        String clave = id.toString();
        Future<?> f = hilos.submit(() -> {
            try {
                enviar(responder(id, metodo, params));
            } finally {
                enCurso.remove(clave);
            }
        });
        enCurso.put(clave, f);
    }

    private void notificacion(String metodo, JsonNode params) {
        if ("notifications/cancelled".equals(metodo)) {
            Future<?> f = enCurso.remove(params.path("requestId").toString());
            if (f != null) f.cancel(true);
        }
        // notifications/initialized y demás: nada que hacer
    }

    ObjectNode responder(JsonNode id, String metodo, JsonNode params) {
        try {
            return switch (metodo) {
                case "initialize" -> ok(id, inicializar(params));
                case "ping" -> ok(id, F.objectNode());
                case "tools/list" -> ok(id, F.objectNode().set("tools", herramientas.lista()));
                case "tools/call" -> {
                    String nombre = params.path("name").asText(null);
                    if (nombre == null || !herramientas.existe(nombre)) {
                        yield error(id, INVALID_PARAMS, "Herramienta desconocida: " + nombre);
                    }
                    JsonNode args = params.path("arguments");
                    Progreso progreso = progreso(params.path("_meta").get("progressToken"));
                    yield ok(id, herramientas.llamar(nombre, args.isObject() ? (ObjectNode) args : F.objectNode(), progreso));
                }
                case "prompts/list" -> ok(id, F.objectNode().set("prompts", Prompts.lista()));
                case "prompts/get" -> {
                    ObjectNode p = Prompts.obtener(params.path("name").asText(""), params.path("arguments"));
                    yield p != null ? ok(id, p) : error(id, INVALID_PARAMS, "Prompt desconocido");
                }
                default -> error(id, METHOD_NOT_FOUND, "Método no soportado: " + metodo);
            };
        } catch (Exception e) {
            return error(id, INTERNAL_ERROR, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    private ObjectNode inicializar(JsonNode params) {
        String pedida = params.path("protocolVersion").asText("");
        ObjectNode r = F.objectNode();
        r.put("protocolVersion", VERSIONES.contains(pedida) ? pedida : VERSION_PREFERIDA);
        ObjectNode caps = r.putObject("capabilities");
        caps.putObject("tools");
        caps.putObject("prompts");
        ObjectNode info = r.putObject("serverInfo");
        info.put("name", "penke");
        info.put("title", "Penké — firma electrónica");
        info.put("version", BuildInfo.VERSION);
        r.put("instructions", Prompts.INSTRUCCIONES);
        return r;
    }

    /** Avisos de progreso mientras una herramienta espera (si el cliente los pidió). */
    public interface Progreso {
        Progreso NINGUNO = mensaje -> {};
        void avisar(String mensaje);
    }

    private Progreso progreso(JsonNode token) {
        if (token == null || token.isNull()) return Progreso.NINGUNO;
        int[] n = {0};
        return mensaje -> {
            ObjectNode p = F.objectNode();
            p.set("progressToken", token);
            p.put("progress", ++n[0]);
            p.put("message", mensaje);
            ObjectNode notif = F.objectNode();
            notif.put("jsonrpc", "2.0");
            notif.put("method", "notifications/progress");
            notif.set("params", p);
            enviar(notif);
        };
    }

    private static ObjectNode ok(JsonNode id, JsonNode result) {
        ObjectNode r = F.objectNode();
        r.put("jsonrpc", "2.0");
        r.set("id", id);
        r.set("result", result);
        return r;
    }

    static ObjectNode error(JsonNode id, int codigo, String mensaje) {
        ObjectNode r = F.objectNode();
        r.put("jsonrpc", "2.0");
        r.set("id", id != null ? id : F.nullNode());
        ObjectNode e = r.putObject("error");
        e.put("code", codigo);
        e.put("message", mensaje);
        return r;
    }

    private synchronized void enviar(JsonNode msg) {
        try {
            salida.println(mapper.writeValueAsString(msg));
        } catch (Exception e) {
            System.err.println("No se pudo escribir la respuesta MCP: " + e);
        }
    }

    static ArrayNode arreglo() { return F.arrayNode(); }
}
