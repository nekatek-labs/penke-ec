package com.nekateklabs.penke.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VerificationRegistryTest {

    static final ObjectMapper MAPPER = new ObjectMapper();

    static final CertProfile EMPRESA = new CertProfile(CertProfile.Tipo.REPRESENTANTE_LEGAL,
        "CHARLIE ALEXANDER CARDENAS TOLEDO", "1712345675", "1999320380001", "NEKATEKLABS S.A.S.", "GERENTE GENERAL");
    static final CertProfile PERSONA = new CertProfile(CertProfile.Tipo.PERSONA_NATURAL,
        "ANA LÓPEZ", "1712345678", "", "", "");

    @TempDir
    Path tmp;

    HttpServer server;
    final List<String> recibidos = new ArrayList<>();
    final AtomicInteger status = new AtomicInteger(201);

    /** Servidor local que imita POST /api/v/registrar respondiendo con `status`. */
    private String levantarServidor() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v/registrar", ex -> {
            recibidos.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.sendResponseHeaders(status.get(), -1);
            ex.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void apagar() {
        if (server != null) server.stop(0);
    }

    @Test
    void id_tiene_22_caracteres_base64url_y_no_se_repite() {
        String a = VerificationRegistry.nuevoId(), b = VerificationRegistry.nuevoId();
        assertTrue(a.matches("[A-Za-z0-9_-]{22}"), a);
        assertNotEquals(a, b);
    }

    @Test
    @SuppressWarnings("unchecked")
    void registro_de_empresa_tiene_el_formato_que_valida_la_landing() throws Exception {
        byte[] pdf = "%PDF-1.7 firmado".getBytes(StandardCharsets.US_ASCII);
        byte[] json = VerificationRegistry.registro("AAAAAAAAAAAAAAAAAAAAAA", pdf, "2026-09-30T13:50:45-05:00", EMPRESA, "3f9a");
        Map<String, Object> r = MAPPER.readValue(json, Map.class);

        assertEquals(1, r.get("v"));
        assertEquals(VerificationRegistry.sha256Hex(pdf), r.get("sha256"));
        assertTrue(((String) r.get("sha256")).matches("[0-9a-f]{64}"));
        assertEquals("REPRESENTANTE_LEGAL", r.get("tipo"));
        assertEquals("NEKATEKLABS S.A.S.", r.get("razonSocial"));
        assertEquals("1999320380001", r.get("ruc"));
        assertEquals("", r.get("cedula"), "En registros de empresa no se publica la cédula");
        assertEquals("3f9a", r.get("serie"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void registro_de_persona_publica_solo_la_cedula_enmascarada() throws Exception {
        Map<String, Object> r = MAPPER.readValue(
            VerificationRegistry.registro("AAAAAAAAAAAAAAAAAAAAAA", new byte[]{1}, "2026-09-30T13:50:45-05:00", PERSONA, "1"),
            Map.class);
        assertEquals("******5678", r.get("cedula"));
    }

    @Test
    void registro_aceptado_queda_registrado_y_no_se_encola() throws Exception {
        VerificationRegistry reg = new VerificationRegistry(levantarServidor(), tmp);
        assertEquals(VerificationRegistry.Estado.REGISTRADO, reg.registrar("id1", "{}".getBytes(), new byte[]{1, 2}));
        assertEquals(1, recibidos.size());
        assertTrue(recibidos.get(0).contains("\"registro\"") && recibidos.get(0).contains("\"firma\""));
        assertEquals(0, reg.reintentarPendientes());
    }

    @Test
    void sin_conexion_se_encola_y_se_envia_al_reintentar() throws Exception {
        String url = levantarServidor();
        status.set(503);
        VerificationRegistry reg = new VerificationRegistry(url, tmp);

        assertEquals(VerificationRegistry.Estado.PENDIENTE, reg.registrar("idPendiente", "{}".getBytes(), new byte[]{1}));
        assertTrue(Files.exists(tmp.resolve("idPendiente.json")));
        assertEquals(1, reg.reintentarPendientes(), "Mientras el servidor falle sigue en la cola");

        status.set(201);
        assertEquals(0, reg.reintentarPendientes());
        assertFalse(Files.exists(tmp.resolve("idPendiente.json")));
    }

    @Test
    void servidor_inalcanzable_deja_el_registro_pendiente() {
        VerificationRegistry reg = new VerificationRegistry("http://127.0.0.1:1", tmp);
        assertEquals(VerificationRegistry.Estado.PENDIENTE, reg.registrar("idOffline", "{}".getBytes(), new byte[]{1}));
        assertTrue(Files.exists(tmp.resolve("idOffline.json")));
    }

    @Test
    void registro_ya_existente_o_rechazado_no_se_reintenta() throws Exception {
        String url = levantarServidor();
        VerificationRegistry reg = new VerificationRegistry(url, tmp);
        status.set(409);
        assertEquals(VerificationRegistry.Estado.REGISTRADO, reg.registrar("idDup", "{}".getBytes(), new byte[]{1}));
        status.set(422);
        assertEquals(VerificationRegistry.Estado.REGISTRADO, reg.registrar("idMalo", "{}".getBytes(), new byte[]{1}));
        assertEquals(0, reg.reintentarPendientes());
    }

    @Test
    void url_de_verificacion_usa_la_base_sin_barra_final() {
        assertEquals("https://penke.nekateklabs.com/v/abc",
            new VerificationRegistry("https://penke.nekateklabs.com/", tmp).url("abc"));
    }
}
