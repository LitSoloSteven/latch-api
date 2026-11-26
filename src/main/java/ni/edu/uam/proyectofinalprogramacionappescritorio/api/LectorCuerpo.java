package ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun;


import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Lectura acotada del cuerpo HTTP. Comprueba Content-Type y limita la entrada
 * a 256 KiB antes de parsear JSON.
 */
public final class LectorCuerpo {
    public static final int LIMITE_BYTES = 256 * 1024;
    public static final int LIMITE_BINARIO_BYTES = 5 * 1024 * 1024;

    private LectorCuerpo() { }

    public static String leerJson(String tipo, String longitud, InputStream cuerpo) throws IOException {
        if (!esJson(tipo)) throw ExcepcionApi.contenidoNoSoportado();
        byte[] bytes = leerAcotado(longitud, cuerpo, LIMITE_BYTES, false,
                "El cuerpo JSON es obligatorio.");
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static byte[] leerBinario(String tipo, String longitud, InputStream cuerpo) throws IOException {
        if (!esOctetStream(tipo)) throw ExcepcionApi.contenidoBinarioNoSoportado();
        return leerAcotado(longitud, cuerpo, LIMITE_BINARIO_BYTES, true,
                "El archivo binario es obligatorio.");
    }

    private static byte[] leerAcotado(String longitud, InputStream cuerpo, int limite,
                                      boolean esArchivo, String mensajeVacio) throws IOException {
        if (longitud != null && !longitud.isBlank()) {
            try {
                if (Long.parseLong(longitud.strip()) > limite) {
                    throw esArchivo ? ExcepcionApi.archivoDemasiadoGrande() : ExcepcionApi.cuerpoDemasiadoGrande();
                }
            } catch (NumberFormatException e) {
                throw ExcepcionApi.solicitudInvalida("El Content-Length no es válido.");
            }
        }

        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        try (InputStream entrada = cuerpo) {
            int leidos;
            while ((leidos = entrada.read(buffer)) != -1) {
                total += leidos;
                if (total > limite) {
                    throw esArchivo ? ExcepcionApi.archivoDemasiadoGrande() : ExcepcionApi.cuerpoDemasiadoGrande();
                }
                salida.write(buffer, 0, leidos);
            }
        }

        if (total == 0) throw ExcepcionApi.solicitudInvalida(mensajeVacio);
        return salida.toByteArray();
    }

    private static boolean esJson(String contentType) {
        if (contentType == null || contentType.isBlank()) return false;
        int separador = contentType.indexOf(';');
        String base = (separador >= 0 ? contentType.substring(0, separador) : contentType).strip();
        return "application/json".equalsIgnoreCase(base);
    }

    private static boolean esOctetStream(String contentType) {
        if (contentType == null || contentType.isBlank()) return false;
        int separador = contentType.indexOf(';');
        String base = (separador >= 0 ? contentType.substring(0, separador) : contentType).strip();
        return "application/octet-stream".equalsIgnoreCase(base);
    }
}
