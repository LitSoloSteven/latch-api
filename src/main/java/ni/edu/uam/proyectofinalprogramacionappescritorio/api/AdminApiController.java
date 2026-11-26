package ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.admin.RutasAdmin;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AdminApiController {
    private final RutasAdmin rutas;

    @GetMapping({"/api/v1/usuarios", "/api/v1/usuarios/"})
    public ResponseEntity<String> listarUsuarios(HttpServletRequest peticion) {
        return RespuestasApi.json(rutas.listarUsuarios(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/usuarios", "/api/v1/usuarios/"})
    public ResponseEntity<String> crearUsuario(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.crearUsuario(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/usuarios/{id}/rol", "/api/v1/usuarios/{id}/rol/"})
    public ResponseEntity<String> cambiarRol(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.cambiarRol(PeticionSpring.desde(peticion)));
    }

    @PatchMapping({"/api/v1/usuarios/{id}/estado", "/api/v1/usuarios/{id}/estado/"})
    public ResponseEntity<String> cambiarEstadoUsuario(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.cambiarEstadoUsuario(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/usuarios/{id}/restablecer-password", "/api/v1/usuarios/{id}/restablecer-password/"})
    public ResponseEntity<String> restablecerPassword(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.restablecerPassword(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/usuarios/{id}/desbloquear", "/api/v1/usuarios/{id}/desbloquear/"})
    public ResponseEntity<Void> desbloquearUsuario(HttpServletRequest peticion) {
        rutas.desbloquearUsuario(PeticionSpring.desde(peticion));
        return ResponseEntity.noContent().build();
    }

    @GetMapping({"/api/v1/configuracion/inactividad", "/api/v1/configuracion/inactividad/"})
    public ResponseEntity<String> inactividad(HttpServletRequest peticion) {
        return RespuestasApi.json(rutas.inactividad(PeticionSpring.desde(peticion)));
    }

    @GetMapping({"/api/v1/admin/emisor", "/api/v1/admin/emisor/"})
    public ResponseEntity<String> obtenerEmisor(HttpServletRequest peticion) {
        return RespuestasApi.json(rutas.obtenerEmisor(PeticionSpring.desde(peticion)));
    }

    @PutMapping({"/api/v1/admin/emisor", "/api/v1/admin/emisor/"})
    public ResponseEntity<String> guardarEmisor(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.guardarEmisor(PeticionSpring.desde(peticion)));
    }

    @GetMapping({"/api/v1/admin/parametros", "/api/v1/admin/parametros/"})
    public ResponseEntity<String> listarParametros(HttpServletRequest peticion) {
        return RespuestasApi.json(rutas.listarParametros(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/admin/parametros", "/api/v1/admin/parametros/"})
    public ResponseEntity<String> registrarParametro(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.registrarParametro(PeticionSpring.desde(peticion)));
    }

    @GetMapping({"/api/v1/admin/auditoria", "/api/v1/admin/auditoria/"})
    public ResponseEntity<String> consultarAuditoria(HttpServletRequest peticion) {
        return RespuestasApi.json(rutas.consultarAuditoria(PeticionSpring.desde(peticion)));
    }

    @GetMapping({"/api/v1/admin/respaldos/estado", "/api/v1/admin/respaldos/estado/"})
    public ResponseEntity<String> estadoRespaldo(HttpServletRequest peticion) {
        return RespuestasApi.json(rutas.estadoRespaldo(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/admin/respaldos", "/api/v1/admin/respaldos/"})
    public ResponseEntity<String> crearRespaldo(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.crearRespaldo(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/admin/respaldos/verificar", "/api/v1/admin/respaldos/verificar/"})
    public ResponseEntity<String> verificarRespaldo(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.verificarRespaldo(PeticionSpring.desde(peticion)));
    }

    @PostMapping({"/api/v1/admin/respaldos/restaurar", "/api/v1/admin/respaldos/restaurar/"})
    public ResponseEntity<String> restaurarRespaldo(HttpServletRequest peticion) throws Exception {
        return RespuestasApi.json(rutas.restaurarRespaldo(PeticionSpring.desde(peticion)));
    }
}
