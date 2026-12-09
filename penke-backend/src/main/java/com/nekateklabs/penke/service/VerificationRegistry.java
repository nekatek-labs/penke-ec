package com.nekateklabs.penke.service;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Registros de verificación del QR (/v/&lt;id&gt; en la landing de Penké).
 *
 * El registro (JSON) se firma con el mismo certificado del PDF, así el
 * servidor puede comprobar quién lo emitió. Si no hay conexión al firmar, el
 * registro queda en una cola local y se reintenta en segundo plano; mientras
 * tanto la página del QR muestra "registro no encontrado".
 */
public class VerificationRegistry {

    public enum Estado { REGISTRADO, PENDIENTE }

    public static final String DEFAULT_BASE_URL = "https://penke.nekateklabs.com";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String baseUrl;
    private final Path colaDir;
    private HttpClient http;

    public VerificationRegistry(String baseUrl, Path colaDir) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.colaDir = colaDir;
    }

    /**
     * Se crea al primer envío, no al arrancar: construir el HttpClient abre un Selector (pipe por
     * loopback), que falla en entornos que bloquean sockets locales y tumbaba todo el servidor MCP.
     */
    private synchronized HttpClient http() {
        if (http == null) http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        return http;
    }

    /** PENKE_VERIFY_BASE permite apuntar a un servidor local en pruebas. */
    public static VerificationRegistry fromEnvironment() {
        String base = System.getenv("PENKE_VERIFY_BASE");
        return new VerificationRegistry(base != null && !base.isBlank() ? base : DEFAULT_BASE_URL, defaultColaDir());
    }

    static Path defaultColaDir() {
        String localAppData = System.getenv("LOCALAPPDATA");
        Path base = localAppData != null ? Paths.get(localAppData, "Penke") : Paths.get(System.getProperty("user.home"), ".penke");
        return base.resolve("verificaciones-pendientes");
    }

    /** 128 bits aleatorios en base64url: 22 caracteres, no adivinables. */
    public static String nuevoId() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    public String url(String id) {
        return baseUrl + "/v/" + id;
    }

    public static String sha256Hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** JSON del registro, en el formato que valida la landing (src/lib/verification.ts). */
    public static byte[] registro(String id, byte[] pdfFirmado, String fechaIso, CertProfile perfil, String serieHex)
            throws IOException {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("v", 1);
        r.put("id", id);
        r.put("sha256", sha256Hex(pdfFirmado));
        r.put("fecha", fechaIso);
        r.put("tipo", perfil.tipo().name());
        r.put("nombre", perfil.nombre());
        r.put("cargo", perfil.cargo());
        r.put("razonSocial", perfil.razonSocial());
        r.put("ruc", perfil.ruc());
        r.put("cedula", perfil.esEmpresa() ? "" : perfil.cedulaEnmascarada());
        r.put("serie", serieHex);
        return MAPPER.writeValueAsBytes(r);
    }

    /** Envía el registro; si falla lo deja en la cola local. Nunca lanza por errores de red. */
    public Estado registrar(String id, byte[] registro, byte[] firmaCms) {
        byte[] body;
        try {
            body = MAPPER.writeValueAsBytes(Map.of(
                "registro", Base64.getEncoder().encodeToString(registro),
                "firma", Base64.getEncoder().encodeToString(firmaCms)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        if (enviar(body)) return Estado.REGISTRADO;
        encolar(id, body);
        return Estado.PENDIENTE;
    }

    /** true si el servidor aceptó el registro o ya lo tenía (409). */
    boolean enviar(byte[] body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v/registrar"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
            HttpResponse<String> res = http().send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 201 || res.statusCode() == 409) return true;
            if (res.statusCode() == 422 || res.statusCode() == 400) {
                // El servidor rechazó el contenido: reintentar no lo arreglará
                System.err.println("Registro de verificación rechazado: " + res.body());
                return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private void encolar(String id, byte[] body) {
        try {
            Files.createDirectories(colaDir);
            Path tmp = colaDir.resolve(id + ".json.tmp");
            Files.write(tmp, body);
            Files.move(tmp, colaDir.resolve(id + ".json"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("No se pudo guardar el registro pendiente " + id + ": " + e.getMessage());
        }
    }

    /** Reintenta los registros pendientes; devuelve cuántos quedaron en la cola. */
    public int reintentarPendientes() {
        if (!Files.isDirectory(colaDir)) return 0;
        int restantes = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(colaDir, "*.json")) {
            for (Path f : files) {
                try {
                    if (enviar(Files.readAllBytes(f))) Files.deleteIfExists(f);
                    else restantes++;
                } catch (IOException e) {
                    restantes++;
                }
            }
        } catch (IOException ignored) {}
        return restantes;
    }

    /** Hilo en segundo plano que vacía la cola cada 5 minutos. */
    public void iniciarReintentos() {
        var scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "penke-verificaciones");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::reintentarPendientes, 30, 300, TimeUnit.SECONDS);
    }
}
