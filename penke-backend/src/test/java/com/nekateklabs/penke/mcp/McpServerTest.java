package com.nekateklabs.penke.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nekateklabs.penke.mcp.Confirmador.Aprobacion;
import com.nekateklabs.penke.mcp.Confirmador.OpcionCert;
import com.nekateklabs.penke.mcp.Confirmador.Solicitud;
import com.nekateklabs.penke.service.CertValidator;
import com.nekateklabs.penke.service.FirmaService;
import com.nekateklabs.penke.service.VerificationRegistry;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class McpServerTest {

    static final ObjectMapper M = new ObjectMapper();
    static final char[] CLAVE = "secreta123".toCharArray();
    static KeyPair keys;
    static X509Certificate cert;

    @TempDir
    Path tmp;

    Path p12;
    Path pdf;
    /** Lo que hace la "persona" en la ventana: null cancela. */
    char[] respuesta;
    final List<Solicitud> pedidas = new ArrayList<>();
    Herramientas herramientas;

    @BeforeAll
    static void certificado() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keys = gen.generateKeyPair();
        X500Name name = new X500Name("CN=ANA LUCÍA TORRES,C=EC");
        Date now = new Date();
        cert = new JcaX509CertificateConverter().getCertificate(
            new JcaX509v3CertificateBuilder(name, BigInteger.valueOf(9),
                new Date(now.getTime() - 86_400_000L), new Date(now.getTime() + 86_400_000L * 365),
                name, keys.getPublic())
                .build(new JcaContentSignerBuilder("SHA256withRSA").build(keys.getPrivate())));
    }

    @BeforeEach
    void preparar() throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("firma", keys.getPrivate(), CLAVE, new Certificate[]{ cert });
        p12 = tmp.resolve("ana.p12");
        try (OutputStream out = Files.newOutputStream(p12)) { ks.store(out, CLAVE); }

        pdf = tmp.resolve("acta.pdf");
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDType1Font helv = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.setLineWidth(0.8f);
                cs.moveTo(200, 300);
                cs.lineTo(400, 300);
                cs.stroke();
                float w = helv.getStringWidth("Ana Torres") / 1000 * 10;
                cs.beginText();
                cs.setFont(helv, 10);
                cs.newLineAtOffset(300 - w / 2, 285);
                cs.showText("Ana Torres");
                cs.endText();
            }
            doc.save(pdf.toFile());
        }

        respuesta = CLAVE.clone();
        Confirmador persona = (Solicitud s, Confirmador.Abridor abridor) -> {
            pedidas.add(s);
            if (respuesta == null) return Optional.empty();
            OpcionCert c = s.sugerida() != null ? s.sugerida() : OpcionCert.archivo(p12.toString(), "ana.p12");
            try {
                return Optional.of(new Aprobacion(abridor.abrir(c, respuesta), c, s.qrVerificable()));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        herramientas = new Herramientas(
            new FirmaService(new VerificationRegistry("http://127.0.0.1:1", tmp.resolve("cola"))),
            persona,
            c -> new CertValidator.Resultado(CertValidator.Estado.VALIDO, "ok", null),
            new CertificadosRecordados(tmp.resolve("recordados.json")),
            List::of);
    }

    /** Envía las líneas al servidor y devuelve las respuestas por id. */
    private Map<Integer, JsonNode> conversar(String... lineas) throws Exception {
        String entrada = String.join("\n", lineas) + "\n";
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        new McpServer(herramientas).atender(new ByteArrayInputStream(entrada.getBytes(StandardCharsets.UTF_8)), salida);
        Map<Integer, JsonNode> r = new java.util.HashMap<>();
        for (String l : salida.toString(StandardCharsets.UTF_8).split("\n")) {
            if (l.isBlank()) continue;
            JsonNode n = M.readTree(l);
            assertEquals("2.0", n.path("jsonrpc").asText(), "Solo JSON-RPC por stdout: " + l);
            if (n.has("id")) r.put(n.get("id").asInt(), n);
        }
        return r;
    }

    private static String llamada(int id, String herramienta, Object args) throws Exception {
        return M.writeValueAsString(Map.of("jsonrpc", "2.0", "id", id, "method", "tools/call",
            "params", Map.of("name", herramienta, "arguments", args)));
    }

    private static JsonNode datos(JsonNode respuesta) throws Exception {
        return M.readTree(respuesta.path("result").path("content").get(0).path("text").asText());
    }

    @Test
    void inicializa_y_lista_herramientas_y_prompt() throws Exception {
        Map<Integer, JsonNode> r = conversar(
            "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\","
                + "\"capabilities\":{},\"clientInfo\":{\"name\":\"prueba\",\"version\":\"1\"}}}",
            "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",
            "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}",
            "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"prompts/get\",\"params\":{\"name\":\"firmar_documento\",\"arguments\":{\"ruta\":\"C:/a.pdf\"}}}",
            "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"no/existe\"}",
            "{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"ping\"}",
            "esto no es json");

        JsonNode init = r.get(1).path("result");
        assertEquals("2025-06-18", init.path("protocolVersion").asText());
        assertEquals("penke", init.path("serverInfo").path("name").asText());
        assertTrue(init.path("capabilities").has("tools"));

        List<String> nombres = new ArrayList<>();
        r.get(2).path("result").path("tools").forEach(t -> nombres.add(t.path("name").asText()));
        assertEquals(List.of("analizar_pdf", "vista_previa", "firmar", "verificar", "certificados"), nombres);

        String guia = r.get(3).path("result").path("messages").get(0).path("content").path("text").asText();
        assertTrue(guia.contains("C:/a.pdf") && guia.contains("analizar_pdf"));
        assertEquals(McpServer.METHOD_NOT_FOUND, r.get(4).path("error").path("code").asInt());
        assertTrue(r.get(5).has("result"));
    }

    @Test
    void version_desconocida_recibe_la_preferida() throws Exception {
        JsonNode r = conversar("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"1999-01-01\"}}").get(1);
        assertEquals(McpServer.VERSION_PREFERIDA, r.path("result").path("protocolVersion").asText());
    }

    @Test
    void analiza_muestra_firma_y_verifica() throws Exception {
        Map<Integer, JsonNode> r = conversar(
            llamada(1, "analizar_pdf", Map.of("ruta", pdf.toString())),
            llamada(2, "vista_previa", Map.of("ruta", pdf.toString())));
        JsonNode analisis = datos(r.get(1));
        assertFalse(r.get(1).path("result").path("isError").asBoolean());
        int recomendado = analisis.path("recomendado").asInt();
        assertTrue(recomendado > 0, "Encuentra la línea: " + analisis);

        JsonNode imagen = r.get(2).path("result").path("content").get(0);
        assertEquals("image", imagen.path("type").asText());
        byte[] png = Base64.getDecoder().decode(imagen.path("data").asText());
        assertEquals((byte) 0x89, png[0], "Es un PNG");

        // La firma usa el número de lugar del análisis (en la misma sesión)
        Map<Integer, JsonNode> f = conversarConAnalisis(
            llamada(3, "firmar", Map.of("ruta", pdf.toString(), "ubicaciones", List.of(Map.of("candidato", recomendado)),
                "certificado", p12.toString(), "razon", "Aprobado")));
        JsonNode firmado = datos(f.get(3));
        assertFalse(f.get(3).path("result").path("isError").asBoolean(), firmado.toString());
        Path salida = Path.of(firmado.path("rutaFirmado").asText());
        assertEquals(tmp.resolve("Penké Firmas").resolve("acta_penke.pdf"), salida);
        assertEquals("ANA LUCÍA TORRES", firmado.path("firmante").asText());
        try (PDDocument d = Loader.loadPDF(salida.toFile())) {
            assertEquals(1, d.getSignatureDictionaries().size());
        }
        assertTrue(Files.exists(pdf), "El original no se toca");
        assertEquals("Aprobado", pedidas.get(0).razon());
        assertEquals("Página 1 · lugar " + recomendado, pedidas.get(0).lugares().get(0).titulo());
        assertNotNull(pedidas.get(0).miniatura(), "La ventana muestra de cerca dónde queda el sello");

        // Queda recordado (sin contraseña) para la próxima vez
        JsonNode certs = datos(conversar(llamada(4, "certificados", Map.of())).get(4));
        assertEquals(p12.toString(), certs.path("archivos").get(0).path("ruta").asText());
        assertFalse(Files.readString(tmp.resolve("recordados.json")).contains("secreta"));

        JsonNode ver = datos(conversar(llamada(5, "verificar", Map.of("ruta", salida.toString()))).get(5));
        assertEquals(1, ver.path("firmas").size());
        assertEquals("ANA LUCÍA TORRES", ver.path("firmas").get(0).path("firmante").asText());
    }

    /** Analiza y luego envía las líneas, con el mismo servidor de herramientas. */
    private Map<Integer, JsonNode> conversarConAnalisis(String... lineas) throws Exception {
        List<String> todas = new ArrayList<>();
        todas.add(llamada(99, "analizar_pdf", Map.of("ruta", pdf.toString())));
        todas.addAll(List.of(lineas));
        // La firma debe ver el análisis: se espera a que termine antes de mandarla
        conversar(todas.get(0));
        return conversar(lineas);
    }

    @Test
    void posicion_a_mano_y_cancelacion() throws Exception {
        respuesta = null;
        JsonNode r = conversar(llamada(1, "firmar", Map.of("ruta", pdf.toString(),
            "ubicaciones", List.of(Map.of("pagina", 1, "left", 40, "bottom", 700, "escala", 0.8))))).get(1);
        assertTrue(r.path("result").path("isError").asBoolean());
        assertEquals("CANCELADO", datos(r).path("code").asText());
        assertEquals(1, pedidas.size(), "Se le preguntó a la persona");
        assertFalse(Files.exists(tmp.resolve("Penké Firmas")), "Cancelado no escribe nada");
    }

    @Test
    void errores_claros_antes_de_preguntar() throws Exception {
        Map<Integer, JsonNode> r = conversar(
            llamada(1, "firmar", Map.of("ruta", pdf.toString(), "ubicaciones", List.of(Map.of("candidato", 1)))),
            llamada(2, "firmar", Map.of("ruta", pdf.toString(),
                "ubicaciones", List.of(Map.of("pagina", 1, "left", 500, "bottom", 60, "escala", 1)))),
            llamada(3, "firmar", Map.of("ruta", pdf.toString(),
                "ubicaciones", List.of(Map.of("pagina", 1, "left", 40, "bottom", 60, "escala", 0.2)))),
            llamada(4, "analizar_pdf", Map.of("ruta", tmp.resolve("no.pdf").toString())),
            llamada(5, "firmar", Map.of("ruta", pdf.toString(), "certificado", tmp.resolve("x.txt").toString(),
                "ubicaciones", List.of(Map.of("pagina", 1, "left", 40, "bottom", 60)))));
        assertEquals("ANALISIS_VENCIDO", datos(r.get(1)).path("code").asText());
        assertEquals("STAMP_OUT_OF_BOUNDS", datos(r.get(2)).path("code").asText());
        assertEquals("ESCALA_INVALIDA", datos(r.get(3)).path("code").asText());
        assertEquals("DOCUMENT_NOT_FOUND", datos(r.get(4)).path("code").asText());
        assertEquals("CERTIFICADO_INVALIDO", datos(r.get(5)).path("code").asText());
        assertTrue(pedidas.isEmpty(), "Nada de eso llega a la ventana");
    }

    @Test
    void clave_incorrecta_no_firma() throws Exception {
        respuesta = "otra".toCharArray();
        // La ventana real deja reintentar; aquí la persona simulada se rinde y el error sube
        JsonNode r = conversar(llamada(1, "firmar", Map.of("ruta", pdf.toString(), "certificado", p12.toString(),
            "ubicaciones", List.of(Map.of("pagina", 1, "left", 40, "bottom", 700))))).get(1);
        assertTrue(r.path("result").path("isError").asBoolean());
        assertFalse(Files.exists(tmp.resolve("Penké Firmas")));
    }
}
