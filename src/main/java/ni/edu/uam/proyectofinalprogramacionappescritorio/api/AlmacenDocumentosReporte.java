package ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ExcepcionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.DocumentoReporte;

import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Caché temporal acotada de documentos generados en el servidor (LRU máx. 16, TTL 15 min),
 * aislada por usuario propietario.
 */
public final class AlmacenDocumentosReporte implements AutoCloseable {
    private static final int MAX_DOCUMENTOS = 16;
    private static final Duration TTL = Duration.ofMinutes(15);

    private record Entrada(long usuarioId, DocumentoReporte documento, Instant expiraEn) { }

    private final Map<String, Entrada> entradas = new LinkedHashMap<>(MAX_DOCUMENTOS + 1, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Entrada> eldest) {
            return size() > MAX_DOCUMENTOS;
        }
    };

    public synchronized String guardar(long usuarioId, DocumentoReporte documento) {
        Objects.requireNonNull(documento, "Falta el documento del reporte.");
        limpiarExpirados();
        String id = UUID.randomUUID().toString();
        entradas.put(id, new Entrada(usuarioId, documento, Instant.now().plus(TTL)));
        return id;
    }

    public synchronized DocumentoReporte obtener(long usuarioId, String documentoId) {
        if (documentoId == null || documentoId.isBlank()) {
            throw ExcepcionApi.noEncontrado();
        }
        limpiarExpirados();
        Entrada entrada = entradas.get(documentoId.strip());
        if (entrada == null || entrada.usuarioId() != usuarioId) {
            throw ExcepcionApi.noEncontrado();
        }
        return entrada.documento();
    }

    public synchronized void eliminar(long usuarioId, String documentoId) {
        if (documentoId == null || documentoId.isBlank()) return;
        Entrada entrada = entradas.get(documentoId.strip());
        if (entrada != null && entrada.usuarioId() == usuarioId) {
            entradas.remove(documentoId.strip());
        }
    }

    @Override
    public synchronized void close() {
        entradas.clear();
    }

    private void limpiarExpirados() {
        Instant ahora = Instant.now();
        Iterator<Map.Entry<String, Entrada>> it = entradas.entrySet().iterator();
        while (it.hasNext()) {
            if (!it.next().getValue().expiraEn().isAfter(ahora)) {
                it.remove();
            }
        }
    }
}
