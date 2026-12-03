package com.nekateklabs.penke.mcp;

import com.nekateklabs.penke.service.CertValidator;
import com.nekateklabs.penke.service.FirmaService.Credencial;

import java.util.List;
import java.util.Optional;

/**
 * La confirmación humana antes de firmar. La IA nunca ve la contraseña: la
 * escribe la persona en la ventana que abre esta interfaz.
 */
public interface Confirmador {

    /** Un certificado que se puede elegir: archivo .p12/.pfx o token del almacén de Windows. */
    record OpcionCert(Tipo tipo, String ruta, String alias, String etiqueta) {
        public enum Tipo { ARCHIVO, TOKEN }

        public static OpcionCert archivo(String ruta, String etiqueta) {
            return new OpcionCert(Tipo.ARCHIVO, ruta, null, etiqueta);
        }

        public static OpcionCert token(String alias, String etiqueta) {
            return new OpcionCert(Tipo.TOKEN, null, alias, etiqueta);
        }

        @Override
        public String toString() { return etiqueta; }
    }

    /** Un lugar de firma: «Página 2 · lugar 3» y de qué se trata. */
    record Lugar(String titulo, String detalle) {}

    /** Vista de cerca de dónde queda el sello (PNG) con su pie. */
    record Miniatura(byte[] png, String pie) {}

    /** Lo que se pide firmar, para mostrárselo a la persona. */
    record Solicitud(String documento, String carpeta, List<Lugar> lugares, String razon, String localizacion,
                     boolean qrVerificable, List<OpcionCert> opciones, OpcionCert sugerida, Miniatura miniatura) {}

    /** Certificado abierto y validado. */
    record Abierto(Credencial credencial, CertValidator.Resultado validacion) {}

    /** Abre y valida el certificado elegido; si falla, la ventana muestra el mensaje y deja reintentar. */
    interface Abridor {
        Abierto abrir(OpcionCert cert, char[] clave) throws Exception;
    }

    record Aprobacion(Abierto abierto, OpcionCert cert, boolean qrVerificable) {}

    /**
     * Muestra la solicitud y espera. Vacío si la persona cancela.
     * @throws IllegalStateException si no hay pantalla donde preguntar
     */
    Optional<Aprobacion> confirmar(Solicitud solicitud, Abridor abridor) throws InterruptedException;
}
