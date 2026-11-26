package ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun;

import java.io.IOException;

public interface PeticionApi {
    String parametro(String nombre);

    String consulta(String nombre);

    String cabecera(String nombre);

    SesionApi sesion();

    String leerCuerpo() throws IOException;

    default byte[] leerBinario() throws IOException {
        throw new UnsupportedOperationException("Lectura binaria no soportada.");
    }
}
