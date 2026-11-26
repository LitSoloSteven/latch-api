package ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.CambiarPasswordRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.CambiarPasswordResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ControlIntentosLogin;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ExcepcionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.SesionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.TokenService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AutenticacionService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.UsuarioService;

import java.util.Arrays;
import java.util.Objects;

public final class ServicioLogin {
    private final AutenticacionService autenticacion;
    private final UsuarioService usuarios;
    private final TokenService tokens;
    private final ControlIntentosLogin intentos;

    public ServicioLogin(AutenticacionService autenticacion, TokenService tokens,
                         ControlIntentosLogin intentos) {
        this(autenticacion, null, tokens, intentos);
    }

    public ServicioLogin(AutenticacionService autenticacion, UsuarioService usuarios,
                         TokenService tokens, ControlIntentosLogin intentos) {
        this.autenticacion = Objects.requireNonNull(autenticacion);
        this.usuarios = usuarios;
        this.tokens = Objects.requireNonNull(tokens);
        this.intentos = Objects.requireNonNull(intentos);
    }

    public CambiarPasswordResponse cambiarPasswordPropia(SesionApi sesion, CambiarPasswordRequest solicitud) {
        if (usuarios == null) {
            throw ExcepcionApi.interno();
        }
        if (solicitud == null
                || solicitud.passwordActual() == null || solicitud.passwordActual().isEmpty()
                || solicitud.nuevaPassword() == null || solicitud.nuevaPassword().isEmpty()) {
            throw ExcepcionApi.entidadNoProcesable("Ingresa la contraseña actual y la nueva contraseña.");
        }
        char[] actual = solicitud.passwordActual().toCharArray();
        char[] nueva = solicitud.nuevaPassword().toCharArray();
        long nuevaVersion;
        try {
            nuevaVersion = SesionUsuario.ejecutarComo(sesion.comoUsuario(),
                    () -> usuarios.cambiarPasswordPropia(sesion.comoUsuario(), actual, nueva));
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        } finally {
            Arrays.fill(actual, '\0');
            Arrays.fill(nueva, '\0');
        }
        tokens.revocarUsuario(sesion.usuarioId());
        TokenService.TokenEmitido emitido = tokens.emitir(
                new SesionApi(sesion.usuarioId(), sesion.nombre(), sesion.rol(), nuevaVersion));
        return new CambiarPasswordResponse(emitido.token(), emitido.expiraEn().toString(), nuevaVersion);
    }

    public LoginResponse autenticar(LoginRequest solicitud, String origen) {
        if (solicitud.usuario() == null || solicitud.usuario().isBlank()
                || solicitud.password() == null || solicitud.password().isEmpty()) {
            throw ExcepcionApi.solicitudInvalida("Usuario y contraseña son obligatorios.");
        }
        if (intentos.estaBloqueado(solicitud.usuario(), origen)) {
            throw ExcepcionApi.demasiadosIntentos();
        }

        char[] password = solicitud.password().toCharArray();
        char[] nueva = solicitud.nuevaPassword() == null ? null : solicitud.nuevaPassword().toCharArray();
        SesionUsuario sesion;
        try {
            sesion = autenticacion.autenticar(solicitud.usuario(), password, false, origen, nueva);
        } catch (AutenticacionService.CambioPasswordRequerido e) {
            intentos.registrarExito(solicitud.usuario(), origen);
            throw new ExcepcionApi(409, "CAMBIO_PASSWORD_REQUERIDO", e.getMessage());
        } catch (IllegalArgumentException e) {
            intentos.registrarFallo(solicitud.usuario(), origen);
            throw ExcepcionApi.credencialesInvalidas();
        } finally {
            Arrays.fill(password, '\0');
            if (nueva != null) Arrays.fill(nueva, '\0');
        }
        intentos.registrarExito(solicitud.usuario(), origen);
        TokenService.TokenEmitido emitido = tokens.emitir(
                new SesionApi(sesion.getUsuarioId(), sesion.getNombre(), sesion.getRol(), sesion.getVersion()));
        return new LoginResponse(emitido.token(), emitido.expiraEn().toString(),
                sesion.getRol(), sesion.getUsuarioId(), sesion.getNombre());
    }
}
