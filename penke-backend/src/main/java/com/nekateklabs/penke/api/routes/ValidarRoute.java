package com.nekateklabs.penke.api.routes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nekateklabs.penke.service.CertProfile;
import com.nekateklabs.penke.service.CertValidator;
import com.nekateklabs.penke.service.KeyStores;
import io.javalin.http.Context;
import io.javalin.http.Handler;

import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/** POST /validar { rutaCertificado, clave } → datos del titular y estado del certificado. */
public class ValidarRoute implements Handler {

    private final ObjectMapper mapper = new ObjectMapper();
    private final SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");

    @Override
    @SuppressWarnings("unchecked")
    public void handle(Context ctx) throws Exception {
        Map<String, Object> body = mapper.readValue(ctx.body(), Map.class);
        String rutaCert = body.get("rutaCertificado") != null ? body.get("rutaCertificado").toString() : null;
        String clave    = body.get("clave")           != null ? body.get("clave").toString()           : null;

        if (rutaCert == null || clave == null) {
            ctx.status(400).json(Map.of("error", "Faltan campos: rutaCertificado, clave"));
            return;
        }

        KeyStore ks;
        try {
            ks = KeyStores.pkcs12(Path.of(rutaCert), clave.toCharArray());
        } catch (KeyStores.ClaveIncorrecta e) {
            ctx.status(400).json(Map.of("error", "No se pudo cargar el certificado. Verifica la contraseña."));
            return;
        }

        String alias = KeyStores.aliasDeFirma(ks);
        X509Certificate cert = (X509Certificate) ks.getCertificate(alias);
        CertValidator.Resultado resultado = CertValidator.validar(
            cert, Arrays.asList(ks.getCertificateChain(alias)), new Date(), true);
        CertProfile perfil = CertProfile.from(cert);

        Map<String, Object> resp = new HashMap<>();
        // Sin respuesta de OCSP/CRL se acepta: la revocación se vuelve a consultar al firmar
        resp.put("valido",      resultado.valido() || resultado.estado() == CertValidator.Estado.REVOCACION_DESCONOCIDA);
        resp.put("cedula",      perfil.cedula());
        resp.put("nombre",      perfil.nombre());
        resp.put("apellido",    "");
        resp.put("cargo",       perfil.cargo());
        resp.put("institucion", perfil.razonSocial());
        resp.put("validoDesde", sdf.format(cert.getNotBefore()));
        resp.put("validoHasta", sdf.format(cert.getNotAfter()));
        resp.put("emisor",      cert.getIssuerX500Principal().getName());
        resp.put("caducado",    resultado.estado() == CertValidator.Estado.CADUCADO);
        resp.put("revocado",    resultado.estado() == CertValidator.Estado.REVOCADO);
        resp.put("estado",      resultado.estado().name());
        resp.put("detalle",     resultado.detalle());

        ctx.json(resp);
    }
}
