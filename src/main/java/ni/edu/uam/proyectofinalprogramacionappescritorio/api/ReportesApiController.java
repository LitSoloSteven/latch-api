package ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.RutasReportes;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ReportesApiController {
    private static final MediaType MEDIA_XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final RutasReportes rutas;

    @PostMapping({"/api/v1/reportes/generar", "/api/v1/reportes/generar/"})
    public ResponseEntity<String> generar(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.generar(PeticionSpring.desde(peticion)));
    }

    @GetMapping({"/api/v1/reportes/documentos/{id}/paginas/{indice}",
            "/api/v1/reportes/documentos/{id}/paginas/{indice}/"})
    public ResponseEntity<byte[]> paginaPng(HttpServletRequest peticion) {
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(rutas.paginaPng(PeticionSpring.desde(peticion)));
    }

    @GetMapping({"/api/v1/reportes/documentos/{id}/pdf", "/api/v1/reportes/documentos/{id}/pdf/"})
    public ResponseEntity<byte[]> pdf(HttpServletRequest peticion) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(rutas.pdf(PeticionSpring.desde(peticion)));
    }

    @GetMapping({"/api/v1/reportes/documentos/{id}/xlsx", "/api/v1/reportes/documentos/{id}/xlsx/"})
    public ResponseEntity<byte[]> xlsx(HttpServletRequest peticion) {
        return ResponseEntity.ok()
                .contentType(MEDIA_XLSX)
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(rutas.xlsx(PeticionSpring.desde(peticion)));
    }

    @DeleteMapping({"/api/v1/reportes/documentos/{id}", "/api/v1/reportes/documentos/{id}/"})
    public ResponseEntity<Void> eliminar(HttpServletRequest peticion) {
        rutas.eliminarDocumento(PeticionSpring.desde(peticion));
        return ResponseEntity.noContent().build();
    }

    @GetMapping({"/api/v1/recibos/buscar", "/api/v1/recibos/buscar/"})
    public ResponseEntity<String> buscarRecibos(HttpServletRequest peticion) {
        return RespuestasApi.json(rutas.buscarRecibos(PeticionSpring.desde(peticion)));
    }
}
