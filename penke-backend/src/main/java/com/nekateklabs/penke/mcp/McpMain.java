package com.nekateklabs.penke.mcp;

import com.nekateklabs.penke.service.FirmaService;
import com.nekateklabs.penke.service.VerificationRegistry;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;

/**
 * Punto de entrada del MCP de Penké: un servidor local por stdio que una IA
 * arranca en segundo plano. No abre la app; solo muestra la ventana de
 * confirmación en el momento de firmar.
 *
 * <pre>java -cp penke-backend.jar com.nekateklabs.penke.mcp.McpMain</pre>
 */
public final class McpMain {

    private McpMain() {}

    public static void main(String[] args) throws Exception {
        // stdout es del protocolo: cualquier otra salida (bibliotecas, avisos) va a stderr
        PrintStream protocolo = new PrintStream(new FileOutputStream(FileDescriptor.out), true, "UTF-8");
        System.setOut(System.err);

        VerificationRegistry verificaciones = VerificationRegistry.fromEnvironment();
        Herramientas herramientas = new Herramientas(
            new FirmaService(verificaciones),
            new VentanaConfirmacion(),
            FirmaService::validarCertificado,
            CertificadosRecordados.predeterminado(),
            Herramientas::tokensDeWindows);

        new McpServer(herramientas).atender(System.in, protocolo);
        System.exit(0);
    }
}
