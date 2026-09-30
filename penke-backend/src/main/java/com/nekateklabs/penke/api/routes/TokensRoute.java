package com.nekateklabs.penke.api.routes;

import com.nekateklabs.penke.service.CertProfile;
import io.javalin.http.Context;
import io.javalin.http.Handler;

import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.*;

public class TokensRoute implements Handler {
    @Override
    public void handle(Context ctx) throws Exception {
        List<Map<String, String>> tokens = new ArrayList<>();
        try {
            KeyStore ks = KeyStore.getInstance("Windows-MY");
            ks.load(null, null);
            SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy");
            Enumeration<String> aliases = ks.aliases();
            while (aliases.hasMoreElements()) {
                String alias = aliases.nextElement();
                try {
                    if (!ks.isKeyEntry(alias)) continue;
                    X509Certificate cert = (X509Certificate) ks.getCertificate(alias);
                    if (cert == null || new Date().after(cert.getNotAfter())) continue;
                    Map<String, String> info = new HashMap<>();
                    info.put("alias", alias);
                    info.put("validoHasta", sdf.format(cert.getNotAfter()));
                    CertProfile perfil = CertProfile.from(cert);
                    info.put("nombre",      perfil.nombre());
                    info.put("cedula",      perfil.cedula());
                    info.put("cargo",       perfil.cargo());
                    info.put("institucion", perfil.razonSocial());
                    tokens.add(info);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        ctx.json(Map.of("tokens", tokens));
    }
}
