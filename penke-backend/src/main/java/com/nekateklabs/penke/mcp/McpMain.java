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
        if (args.length > 0 && "--config".equals(args[0])) {
            System.out.println(configuracion());
            return;
        }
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

    /**
     * La configuración para pegar en el cliente MCP (Claude Desktop, Cursor…),
     * con las rutas reales de este Java y de este JAR.
     */
    static String configuracion() throws Exception {
        String ejecutable = java.nio.file.Path.of(System.getProperty("java.home"), "bin",
            System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java").toString();
        String jar = java.nio.file.Path.of(McpMain.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        com.fasterxml.jackson.databind.node.ObjectNode raiz = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        com.fasterxml.jackson.databind.node.ObjectNode penke = raiz.putObject("mcpServers").putObject("penke");
        penke.put("command", ejecutable);
        penke.putArray("args").add("-cp").add(jar).add(McpMain.class.getName());
        return raiz.toPrettyString() + "\n\nClaude Code:\n  claude mcp add penke --scope user -- \"" + ejecutable + "\" -cp \""
            + jar + "\" " + McpMain.class.getName();
    }
}
