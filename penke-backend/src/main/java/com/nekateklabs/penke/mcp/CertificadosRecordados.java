package com.nekateklabs.penke.mcp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Archivos de certificado con los que ya se firmó desde el MCP, para
 * ofrecerlos la próxima vez. Solo se guarda la ruta y los datos públicos del
 * titular; nunca la contraseña.
 */
public final class CertificadosRecordados {

    public record Recordado(String ruta, String nombre, String cedula, String validoHasta, String usado) {}

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAXIMO = 10;

    private final Path archivo;

    public CertificadosRecordados(Path archivo) {
        this.archivo = archivo;
    }

    public static CertificadosRecordados predeterminado() {
        String local = System.getenv("LOCALAPPDATA");
        Path base = local != null ? Paths.get(local, "Penke") : Paths.get(System.getProperty("user.home"), ".penke");
        return new CertificadosRecordados(base.resolve("mcp").resolve("certificados.json"));
    }

    /** Los recordados cuyo archivo sigue existiendo, el último usado primero. */
    public synchronized List<Recordado> lista() {
        if (!Files.isRegularFile(archivo)) return List.of();
        try {
            List<Recordado> todos = MAPPER.readValue(archivo.toFile(), new TypeReference<List<Recordado>>() {});
            return todos.stream()
                .filter(r -> r.ruta() != null && Files.isRegularFile(Path.of(r.ruta())))
                .sorted(Comparator.comparing(Recordado::usado, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    public synchronized void recordar(String ruta, String nombre, String cedula, String validoHasta) {
        try {
            String normal = Path.of(ruta).toAbsolutePath().normalize().toString();
            List<Recordado> nuevos = new ArrayList<>();
            nuevos.add(new Recordado(normal, nombre, cedula, validoHasta, Instant.now().toString()));
            for (Recordado r : lista()) {
                if (!r.ruta().equalsIgnoreCase(normal) && nuevos.size() < MAXIMO) nuevos.add(r);
            }
            Files.createDirectories(archivo.getParent());
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(archivo.toFile(), nuevos);
        } catch (Exception e) {
            System.err.println("No se pudo recordar el certificado: " + e.getMessage());
        }
    }
}
