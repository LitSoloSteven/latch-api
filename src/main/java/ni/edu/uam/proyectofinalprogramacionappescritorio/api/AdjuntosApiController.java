package ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.adjuntos.RutasAdjuntos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AdjuntoService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AdjuntosApiController {
    private final RutasAdjuntos rutas;

    @GetMapping({"/api/v1/adjuntos", "/api/v1/adjuntos/"})
    public ResponseEntity<String> listar(HttpServletRequest peticion) {
        return RespuestasApi.json(rutas.listar(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/adjuntos", "/api/v1/adjuntos/"})
    public ResponseEntity<String> subir(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.subir(PeticionSpring.desde(peticion)));
    }

    @GetMapping({"/api/v1/adjuntos/{id}/contenido", "/api/v1/adjuntos/{id}/contenido/"})
    public ResponseEntity<byte[]> contenido(HttpServletRequest peticion) {
        AdjuntoService.ContenidoAdjunto contenido = rutas.contenido(PeticionSpring.desde(peticion));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contenido.mime()))
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(contenido.bytes());
    }

    @DeleteMapping({"/api/v1/adjuntos/{id}", "/api/v1/adjuntos/{id}/"})
    public ResponseEntity<Void> eliminar(HttpServletRequest peticion) {
        rutas.desactivar(PeticionSpring.desde(peticion));
        return ResponseEntity.noContent().build();
    }
}
