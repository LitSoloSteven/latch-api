package ni.edu.uam.proyectofinalprogramacionappescritorio.api.admin;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.admin.dto.*;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ControlIntentosLogin;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ExcepcionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.Json;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.PeticionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.RespuestaJson;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.TokenService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.*;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.*;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Rutas HTTP administrativas (usuarios, emisor, parámetros, auditoría y respaldos). */
public final class RutasAdmin {
    private final HibernateTransactions tx;
    private final UsuarioService usuarios;
    private final ConfiguracionService configuracion;
    private final AuditoriaService auditoria;
    private final RespaldoService respaldos;
    private final TokenService tokens;
    private final ControlIntentosLogin controlIntentos;
    private final PermisoService permisos = new PermisoService();

    public RutasAdmin(HibernateTransactions tx,
                      UsuarioService usuarios,
                      ConfiguracionService configuracion,
                      AuditoriaService auditoria,
                      RespaldoService respaldos,
                      TokenService tokens,
                      ControlIntentosLogin controlIntentos) {
        this.tx = Objects.requireNonNull(tx);
        this.usuarios = Objects.requireNonNull(usuarios);
        this.configuracion = Objects.requireNonNull(configuracion);
        this.auditoria = Objects.requireNonNull(auditoria);
        this.respaldos = Objects.requireNonNull(respaldos);
        this.tokens = Objects.requireNonNull(tokens);
        this.controlIntentos = Objects.requireNonNull(controlIntentos);
    }

    public RespuestaJson listarUsuarios(PeticionApi contexto) {
        return RespuestaJson.ok(enSesion(contexto, () -> usuarios.listar(SesionUsuario.getActual())
                .stream().map(RutasAdmin::aUsuario).toList()));
    }

    public RespuestaJson crearUsuario(PeticionApi contexto) throws Exception {
        CrearUsuarioRequest req = Json.leer(contexto.leerCuerpo(), CrearUsuarioRequest.class);
        if (req.nombre() == null || req.nombre().isBlank() || req.password() == null || req.password().isEmpty()) {
            throw ExcepcionApi.entidadNoProcesable("El nombre de usuario y la contraseña son obligatorios.");
        }
        char[] clave = req.password().toCharArray();
        try {
            return RespuestaJson.creado(enSesion(contexto, () -> {
                SesionUsuario identidad = SesionUsuario.getActual();
                Long id = usuarios.crear(identidad, req.nombre(), clave, req.rol());
                return buscarUsuario(identidad, id);
            }));
        } finally {
            Arrays.fill(clave, '\0');
        }
    }

    public RespuestaJson cambiarRol(PeticionApi contexto) throws Exception {
        long id = idUsuario(contexto.parametro("id"));
        CambiarRolRequest req = Json.leer(contexto.leerCuerpo(), CambiarRolRequest.class);
        if (req.rol() == null || req.rol().isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("El rol es obligatorio.");
        }
        UsuarioResponse actualizado = enSesion(contexto, () -> {
            SesionUsuario identidad = SesionUsuario.getActual();
            usuarios.cambiarRol(identidad, id, req.rol().strip());
            return buscarUsuario(identidad, id);
        });
        tokens.revocarUsuario(id);
        return RespuestaJson.ok(actualizado);
    }

    public RespuestaJson cambiarEstadoUsuario(PeticionApi contexto) throws Exception {
        long id = idUsuario(contexto.parametro("id"));
        CambiarEstadoUsuarioRequest req = Json.leer(contexto.leerCuerpo(), CambiarEstadoUsuarioRequest.class);
        if (req.activo() == null) {
            throw ExcepcionApi.entidadNoProcesable("El campo activo es obligatorio.");
        }
        boolean activar = req.activo();
        UsuarioResponse actualizado = enSesion(contexto, () -> {
            SesionUsuario identidad = SesionUsuario.getActual();
            if (activar) {
                usuarios.activar(identidad, id);
            } else {
                usuarios.desactivar(identidad, id);
            }
            return buscarUsuario(identidad, id);
        });
        if (!activar) {
            tokens.revocarUsuario(id);
        }
        return RespuestaJson.ok(actualizado);
    }

    public RespuestaJson restablecerPassword(PeticionApi contexto) throws Exception {
        long id = idUsuario(contexto.parametro("id"));
        RestablecerPasswordRequest req = Json.leer(contexto.leerCuerpo(), RestablecerPasswordRequest.class);
        if (req.nuevaPassword() == null || req.nuevaPassword().isEmpty()) {
            throw ExcepcionApi.entidadNoProcesable("La contraseña temporal es obligatoria.");
        }
        char[] clave = req.nuevaPassword().toCharArray();
        try {
            UsuarioResponse actualizado = enSesion(contexto, () -> {
                SesionUsuario identidad = SesionUsuario.getActual();
                usuarios.restablecerPassword(identidad, id, clave);
                return buscarUsuario(identidad, id);
            });
            tokens.revocarUsuario(id);
            return RespuestaJson.ok(actualizado);
        } finally {
            Arrays.fill(clave, '\0');
        }
    }

    public RespuestaJson desbloquearUsuario(PeticionApi contexto) {
        long id = idUsuario(contexto.parametro("id"));
        enSesion(contexto, () -> {
            usuarios.desbloquearCuenta(SesionUsuario.getActual(), id, controlIntentos);
            return null;
        });
        return RespuestaJson.sinContenido();
    }

    public RespuestaJson inactividad(PeticionApi contexto) {
        int minutos = enSesion(contexto, () -> configuracion.leerMinutosInactividad(SesionUsuario.getActual()));
        return RespuestaJson.ok(new InactividadResponse(minutos));
    }

    public RespuestaJson obtenerEmisor(PeticionApi contexto) {
        Optional<PerfilEmisorDTO> emisor = enSesion(contexto,
                () -> configuracion.consultarPerfilEmisorVigente(SesionUsuario.getActual()));
        return RespuestaJson.ok(emisor
                .map(e -> new PerfilEmisorResponse(true, e.nombre(), e.identificacion(),
                        e.direccion(), e.telefono(), e.correo(), e.resumenVisible()))
                .orElseGet(() -> new PerfilEmisorResponse(false, null, null, null, null, null, null)));
    }

    public RespuestaJson guardarEmisor(PeticionApi contexto) throws Exception {
        PerfilEmisorRequest req = Json.leer(contexto.leerCuerpo(), PerfilEmisorRequest.class);
        PerfilEmisorDTO perfil = new PerfilEmisorDTO(
                req.nombre(), req.identificacion(), req.direccion(), req.telefono(), req.correo());
        ParametroHistorialDTO guardado = enSesion(contexto,
                () -> configuracion.guardarPerfilEmisor(SesionUsuario.getActual(), perfil, req.motivo()));
        return RespuestaJson.ok(aParametro(guardado));
    }

    public RespuestaJson listarParametros(PeticionApi contexto) {
        String clave = contexto.consulta("clave");
        List<ParametroHistorialResponse> lista = enSesion(contexto,
                () -> configuracion.listarHistorialParametros(SesionUsuario.getActual(), clave)
                        .stream().map(RutasAdmin::aParametro).toList());
        return RespuestaJson.ok(lista);
    }

    public RespuestaJson registrarParametro(PeticionApi contexto) throws Exception {
        RegistrarParametroRequest req = Json.leer(contexto.leerCuerpo(), RegistrarParametroRequest.class);
        Instant vigenteDesde = instanteOpcional(req.vigenteDesde(), false);
        ParametroHistorialDTO creado = enSesion(contexto,
                () -> configuracion.registrarParametro(SesionUsuario.getActual(),
                        req.clave(), req.valor(), vigenteDesde, req.motivo()));
        return RespuestaJson.creado(aParametro(creado));
    }

    public RespuestaJson consultarAuditoria(PeticionApi contexto) {
        String usuario = contexto.consulta("usuario");
        String accion = contexto.consulta("accion");
        Instant desde = instanteOpcional(contexto.consulta("desde"), false);
        Instant hasta = instanteOpcional(contexto.consulta("hasta"), true);
        int limite = limiteAuditoria(contexto.consulta("limite"));
        List<AuditoriaRegistroResponse> lista = enSesion(contexto,
                () -> auditoria.consultar(SesionUsuario.getActual(), usuario, accion, desde, hasta, limite)
                        .stream()
                        .map(a -> new AuditoriaRegistroResponse(
                                a.id(),
                                a.actor(),
                                RelojService.presentar(a.instante()),
                                a.correlacion() == null ? null : a.correlacion().toString(),
                                a.accion(),
                                a.referencia()))
                        .toList());
        return RespuestaJson.ok(lista);
    }

    public RespuestaJson estadoRespaldo(PeticionApi contexto) {
        EstadoAlertaRespaldoDTO estado = enSesion(contexto,
                () -> respaldos.consultarEstadoAlerta(SesionUsuario.getActual()));
        return RespuestaJson.ok(new EstadoRespaldoResponse(
                estado.ultimoRespaldoUtc() == null ? null : RelojService.presentar(estado.ultimoRespaldoUtc()),
                estado.horasDesdeUltimo(),
                estado.alertaVencida(),
                estado.mensaje()));
    }

    public RespuestaJson crearRespaldo(PeticionApi contexto) throws Exception {
        CrearRespaldoRequest req = Json.leer(contexto.leerCuerpo(), CrearRespaldoRequest.class);
        if (req.directorioDestino() == null || req.directorioDestino().isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("Selecciona la carpeta de destino del respaldo.");
        }
        if (req.password() == null || req.password().isEmpty()) {
            throw ExcepcionApi.entidadNoProcesable("La contraseña de respaldo es obligatoria.");
        }
        Path destino = Path.of(req.directorioDestino().strip());
        char[] clave = req.password().toCharArray();
        try {
            ResultadoRespaldoDTO res = ejecutarConIdentidad(contexto, () -> {
                try {
                    return respaldos.crearRespaldo(SesionUsuario.getActual(), destino, clave);
                } catch (IllegalArgumentException e) {
                    throw ExcepcionApi.entidadNoProcesable(e.getMessage());
                }
            });
            return RespuestaJson.creado(new ResultadoRespaldoResponse(
                    res.archivo().toString(),
                    res.tamanoBytes(),
                    res.sha256Paquete(),
                    RelojService.presentar(res.corteUtc()),
                    res.cantidadAdjuntos(),
                    res.ultimoNumeroRecibo(),
                    res.duracionMs()));
        } finally {
            Arrays.fill(clave, '\0');
        }
    }

    public RespuestaJson verificarRespaldo(PeticionApi contexto) throws Exception {
        VerificarRespaldoRequest req = Json.leer(contexto.leerCuerpo(), VerificarRespaldoRequest.class);
        if (req.archivoRespaldo() == null || req.archivoRespaldo().isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("Selecciona el archivo de respaldo a verificar.");
        }
        char[] clave = req.password() == null ? new char[0] : req.password().toCharArray();
        try {
            enSesion(contexto, () -> {
                tx.ejecutar(s -> {
                    permisos.exigir(s, SesionUsuario.getActual(), Permiso.CAMBIAR_CONFIGURACION);
                    return null;
                });
                return null;
            });
            ResultadoVerificacionRespaldoDTO ver = respaldos.verificarPaquete(
                    Path.of(req.archivoRespaldo().strip()), clave);
            return RespuestaJson.ok(new ResultadoVerificacionRespaldoResponse(
                    ver.manifiesto().corteLocal(),
                    ver.manifiesto().esquemaVersion(),
                    ver.manifiesto().motorBase(),
                    ver.adjuntosVerificados(),
                    ver.manifiesto().ultimoNumeroRecibo(),
                    ver.sha256Paquete(),
                    ver.duracionMs()));
        } finally {
            Arrays.fill(clave, '\0');
        }
    }

    public RespuestaJson restaurarRespaldo(PeticionApi contexto) throws Exception {
        RestaurarRespaldoRequest req = Json.leer(contexto.leerCuerpo(), RestaurarRespaldoRequest.class);
        if (!req.modoMantenimientoActivo()) {
            throw new ExcepcionApi(422, RestauracionException.CODIGO_CONCILIACION,
                    "ERR-058: Activa la casilla de modo mantenimiento sin sesiones operativas antes de restaurar.");
        }
        if (req.archivoRespaldo() == null || req.archivoRespaldo().isBlank()
                || req.destinoJdbcUrl() == null || req.destinoJdbcUrl().isBlank()
                || req.destinoUsuario() == null || req.destinoUsuario().isBlank()
                || req.directorioAdjuntosDestino() == null || req.directorioAdjuntosDestino().isBlank()) {
            throw ExcepcionApi.entidadNoProcesable(
                    "Completa el paquete de respaldo, la URL JDBC aislada, el usuario destino y la carpeta de adjuntos.");
        }
        Path paquete = Path.of(req.archivoRespaldo().strip());
        Path carpetaAdjuntos = Path.of(req.directorioAdjuntosDestino().strip());
        Path carpetaCopiaPrevia = paquete.toAbsolutePath().normalize().getParent();
        char[] claveRespaldo = req.password() == null ? new char[0] : req.password().toCharArray();
        char[] claveDestino = req.destinoPassword() == null ? new char[0] : req.destinoPassword().toCharArray();
        MotorBaseRespaldo.ConexionJdbc destinoJdbc = new MotorBaseRespaldo.ConexionJdbc(
                req.destinoJdbcUrl().strip(), req.destinoUsuario().strip(), claveDestino);
        Arrays.fill(claveDestino, '\0');
        try {
            ResultadoRestauracionDTO res = ejecutarConIdentidad(contexto, () ->
                    respaldos.restaurarEnEntornoAislado(new RespaldoService.SolicitudRestauracion(
                            SesionUsuario.getActual(), paquete, claveRespaldo, destinoJdbc,
                            carpetaAdjuntos, carpetaCopiaPrevia, true, false, false)));
            return RespuestaJson.ok(new ResultadoRestauracionResponse(
                    res.copiaPreviaBase() == null ? null : res.copiaPreviaBase().toString(),
                    res.copiaPreviaAdjuntos() == null ? null : res.copiaPreviaAdjuntos().toString(),
                    res.directorioAdjuntosRestaurado() == null ? null : res.directorioAdjuntosRestaurado().toString(),
                    res.registroExterno() == null ? null : res.registroExterno().toString(),
                    res.adjuntosVerificados(),
                    res.hashesDiscordantes(),
                    res.duracionMs()));
        } finally {
            Arrays.fill(claveRespaldo, '\0');
        }
    }

    private UsuarioResponse buscarUsuario(SesionUsuario identidad, long id) {
        return usuarios.listar(identidad).stream()
                .filter(u -> Objects.equals(u.id(), id))
                .findFirst()
                .map(RutasAdmin::aUsuario)
                .orElseThrow(ExcepcionApi::noEncontrado);
    }

    private <T> T enSesion(PeticionApi contexto, Supplier<T> operacion) {
        return ejecutarConIdentidad(contexto, () -> {
            try {
                return operacion.get();
            } catch (IllegalArgumentException e) {
                if ("El usuario no existe.".equals(e.getMessage())) {
                    throw ExcepcionApi.noEncontrado();
                }
                throw ExcepcionApi.entidadNoProcesable(e.getMessage());
            } catch (ConflictoDatosException e) {
                throw ExcepcionApi.conflicto(e.getMessage());
            }
        });
    }

    private static <T> T ejecutarConIdentidad(PeticionApi contexto, Supplier<T> operacion) {
        return SesionUsuario.ejecutarComo(contexto.sesion().comoUsuario(), operacion);
    }

    private static UsuarioResponse aUsuario(UsuarioResumenDTO u) {
        return new UsuarioResponse(u.id(), u.nombre(), u.rol(), u.activo(), u.debeCambiarPassword(), u.version());
    }

    private static ParametroHistorialResponse aParametro(ParametroHistorialDTO p) {
        return new ParametroHistorialResponse(
                p.id() == null ? null : p.id().toString(),
                p.clave(),
                p.valor(),
                RelojService.presentar(p.vigenteDesde()),
                p.motivo(),
                RelojService.presentar(p.creadoEn()),
                p.creadoPor());
    }

    private static long idUsuario(String raw) {
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (NullPointerException | NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida("El identificador del usuario no es válido.");
        }
    }

    private static int limiteAuditoria(String raw) {
        if (raw == null || raw.isBlank()) return 200;
        try {
            int n = Integer.parseInt(raw.strip());
            if (n < 1 || n > 500) throw new NumberFormatException();
            return n;
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida("El límite de auditoría debe estar entre 1 y 500.");
        }
    }

    private static Instant instanteOpcional(String raw, boolean finDeDiaSiFecha) {
        if (raw == null || raw.isBlank()) return null;
        String limpio = raw.strip();
        if (limpio.length() == 10) {
            try {
                LocalDate fecha = LocalDate.parse(limpio);
                return finDeDiaSiFecha
                        ? fecha.plusDays(1).atStartOfDay(RelojService.ZONA_OPERATIVA).minusNanos(1).toInstant()
                        : fecha.atStartOfDay(RelojService.ZONA_OPERATIVA).toInstant();
            } catch (DateTimeParseException e) {
                throw ExcepcionApi.solicitudInvalida("La fecha debe tener el formato AAAA-MM-DD.");
            }
        }
        try {
            return Instant.parse(limpio);
        } catch (DateTimeParseException e) {
            try {
                return java.time.OffsetDateTime.parse(limpio).toInstant();
            } catch (DateTimeParseException otro) {
                throw ExcepcionApi.solicitudInvalida("El instante debe usar formato ISO-8601 o AAAA-MM-DD.");
            }
        }
    }
}
