package com.nekateklabs.penke.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** El prompt firmar_documento y las instrucciones que el servidor da a la IA al conectarse. */
final class Prompts {

    private static final JsonNodeFactory F = JsonNodeFactory.instance;

    static final String INSTRUCCIONES = """
        Penké firma PDF con firma electrónica (PAdES) y un sello con QR, con el certificado de la persona \
        (archivo .p12/.pfx o token USB). Flujo: analizar_pdf → vista_previa → preguntar a la persona \
        dónde firmar → firmar. Nunca pidas ni escribas la contraseña del certificado: al firmar, Penké \
        abre una ventana propia donde la persona confirma y la escribe. Si la persona cancela en esa \
        ventana, no reintentes sin que te lo pida.""";

    private Prompts() {}

    static ArrayNode lista() {
        ArrayNode l = F.arrayNode();
        ObjectNode p = l.addObject();
        p.put("name", "firmar_documento");
        p.put("title", "Firmar un PDF con Penké");
        p.put("description", "Guía para encontrar dónde va la firma en un PDF, mostrarlo y firmarlo con Penké.");
        ArrayNode args = p.putArray("arguments");
        ObjectNode ruta = args.addObject();
        ruta.put("name", "ruta");
        ruta.put("description", "Ruta completa del PDF a firmar");
        ruta.put("required", true);
        return l;
    }

    static ObjectNode obtener(String nombre, JsonNode args) {
        if (!"firmar_documento".equals(nombre)) return null;
        String ruta = args.path("ruta").asText("").trim();
        String texto = """
            Quiero firmar este PDF con Penké: %s

            1. Usa analizar_pdf con esa ruta.
            2. Si hay lugares de firma, usa vista_previa en la página del recomendado y muéstrame la imagen. \
            Explícame cada lugar numerado en una línea (página, junto a qué texto, si el sello queda reducido).
            3. Pregúntame dónde firmar: el recomendado, otro número, varios, o una posición que yo indique. \
            Si un lugar dice NO_CABE o QR_MUY_PEQUENO, avísame antes.
            4. Cuando elija, usa firmar con esos lugares. Penké abrirá una ventana para que confirme y \
            escriba mi contraseña; tú no la pidas.
            5. Al terminar, dime dónde quedó el PDF firmado y, si hay, el enlace de verificación.""".formatted(
                ruta.isEmpty() ? "(pregúntame la ruta)" : ruta);

        ObjectNode r = F.objectNode();
        r.put("description", "Firmar un PDF con Penké");
        ObjectNode m = r.putArray("messages").addObject();
        m.put("role", "user");
        ObjectNode c = m.putObject("content");
        c.put("type", "text");
        c.put("text", texto);
        return r;
    }
}
