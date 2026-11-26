package ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.PeticionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ExcepcionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.Json;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.RespuestaJson;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.AnulacionRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CargoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.GeneracionMesRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.PagoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.RevisionMoraRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.ConflictoDatosException;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.RelojService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * API 4: cobranza y pagos. La escritura de pagos exige Idempotency-Key; la
 * anulación es exclusiva del propietario y el estado de cuenta se calcula a
 * una fecha de corte.
 */
public final class RutasPagos {
    private final ServicioPagos servicio;

    public RutasPagos(ServicioPagos servicio) {
        this.servicio = Objects.requireNonNull(servicio);
    }

    public RespuestaJson listarPagos(PeticionApi contexto) {
        int pagina = pagina(contexto.consulta("pagina"));
        int tamano = tamano(contexto.consulta("tamano"));
        String texto = contexto.consulta("texto");
        return RespuestaJson.ok(enSesion(contexto,
                () -> servicio.listarPagos(pagina, tamano, texto)));
    }

    public RespuestaJson listarCargos(PeticionApi contexto) {
        int pagina = pagina(contexto.consulta("pagina"));
        int tamano = tamano(contexto.consulta("tamano"));
        String texto = contexto.consulta("texto");
        return RespuestaJson.ok(enSesion(contexto,
                () -> servicio.listarCargos(pagina, tamano, texto)));
    }

    public RespuestaJson obtenerCargo(PeticionApi contexto) {
        UUID id = identificador(contexto.parametro("id"));
        return RespuestaJson.ok(enSesion(contexto, () -> servicio.obtenerCargo(id)));
    }

    public RespuestaJson crearCargo(PeticionApi contexto) throws Exception {
        CargoRequest solicitud = leer(contexto, CargoRequest.class);
        return RespuestaJson.creado(SesionUsuario.ejecutarComo(
                contexto.sesion().comoUsuario(), () -> servicio.crearCargo(solicitud)));
    }

    public RespuestaJson actualizarCargo(PeticionApi contexto) throws Exception {
        UUID id = identificador(contexto.parametro("id"));
        CargoRequest solicitud = leer(contexto, CargoRequest.class);
        if (solicitud.version() == null || solicitud.version() < 0) {
            throw ExcepcionApi.solicitudInvalida("La versión del cargo es obligatoria.");
        }
        long version = solicitud.version();
        return RespuestaJson.ok(SesionUsuario.ejecutarComo(
                contexto.sesion().comoUsuario(), () -> servicio.actualizarCargo(id, version, solicitud)));
    }

    public RespuestaJson registrarPago(PeticionApi contexto) throws Exception {
        String clave = contexto.cabecera("Idempotency-Key");
        if (clave == null || clave.isBlank()) {
            throw ExcepcionApi.solicitudInvalida(
                    "La cabecera Idempotency-Key es obligatoria.");
        }
        PagoRequest solicitud = leer(contexto, PagoRequest.class);
        try {
            return RespuestaJson.creado(SesionUsuario.ejecutarComo(
                    contexto.sesion().comoUsuario(), () -> servicio.registrar(clave, solicitud)));
        } catch (ConflictoDatosException e) {
            throw ExcepcionApi.conflicto(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
    }

    public RespuestaJson obtenerPago(PeticionApi contexto) {
        UUID id = identificador(contexto.parametro("id"));
        return RespuestaJson.ok(enSesion(contexto, () -> servicio.obtenerPago(id)));
    }

    public RespuestaJson obtenerRecibo(PeticionApi contexto) {
        long numero = numeroRecibo(contexto.parametro("numero"));
        return RespuestaJson.ok(enSesion(contexto, () -> servicio.obtenerRecibo(numero)));
    }

    public RespuestaJson anularPago(PeticionApi contexto) throws Exception {
        UUID id = identificador(contexto.parametro("id"));
        AnulacionRequest solicitud = leer(contexto, AnulacionRequest.class);
        try {
            return RespuestaJson.ok(enSesion(contexto,
                    () -> servicio.anular(id, solicitud.motivo())));
        } catch (ConflictoDatosException e) {
            throw ExcepcionApi.conflicto(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
    }

    public RespuestaJson estadoCuenta(PeticionApi contexto) {
        UUID contratoId = identificador(contexto.parametro("id"));
        LocalDate corte = fechaOpcional(contexto.consulta("corte"));
        return RespuestaJson.ok(enSesion(contexto,
                () -> servicio.estadoCuenta(contratoId, corte)));
    }

    public RespuestaJson consultarCartera(PeticionApi contexto) {
        LocalDate corte = fechaOpcional(contexto.consulta("corte"));
        UUID contratoId = identificadorOpcional(contexto.consulta("contratoId"));
        YearMonth periodo = periodoOpcional(contexto.consulta("periodo"));
        String moneda = contexto.consulta("moneda");
        String texto = contexto.consulta("texto");
        try {
            return RespuestaJson.ok(SesionUsuario.ejecutarComo(
                    contexto.sesion().comoUsuario(),
                    () -> servicio.consultarCartera(corte, contratoId, periodo, moneda, texto)));
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
    }

    public RespuestaJson previsualizarGeneracionMes(PeticionApi contexto) {
        String rawPeriodo = contexto.consulta("periodo");
        YearMonth periodo = (rawPeriodo == null || rawPeriodo.isBlank())
                ? YearMonth.now(RelojService.ZONA_OPERATIVA)
                : periodoOpcional(rawPeriodo);
        return RespuestaJson.ok(SesionUsuario.ejecutarComo(
                contexto.sesion().comoUsuario(),
                () -> servicio.previsualizarGeneracionMes(periodo)));
    }

    public RespuestaJson generarMes(PeticionApi contexto) throws Exception {
        GeneracionMesRequest solicitud = leer(contexto, GeneracionMesRequest.class);
        if (solicitud.periodo() == null || solicitud.periodo().isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("El campo periodo es obligatorio.");
        }
        YearMonth periodo = periodoOpcional(solicitud.periodo());
        return RespuestaJson.ok(SesionUsuario.ejecutarComo(
                contexto.sesion().comoUsuario(),
                () -> servicio.generarMes(periodo)));
    }

    public RespuestaJson revisarMora(PeticionApi contexto) throws Exception {
        String cuerpo = contexto.leerCuerpo();
        RevisionMoraRequest solicitud = (cuerpo == null || cuerpo.isBlank())
                ? new RevisionMoraRequest(null)
                : Json.leer(cuerpo, RevisionMoraRequest.class);
        LocalDate fecha = fechaOpcional(solicitud.fecha());
        return RespuestaJson.ok(SesionUsuario.ejecutarComo(
                contexto.sesion().comoUsuario(),
                () -> servicio.revisarMora(fecha)));
    }

    public RespuestaJson anularCargo(PeticionApi contexto) throws Exception {
        UUID id = identificador(contexto.parametro("id"));
        AnulacionRequest solicitud = leer(contexto, AnulacionRequest.class);
        try {
            return RespuestaJson.ok(SesionUsuario.ejecutarComo(
                    contexto.sesion().comoUsuario(),
                    () -> servicio.anularCargo(id, solicitud.motivo())));
        } catch (ConflictoDatosException e) {
            throw ExcepcionApi.conflicto(e.getMessage());
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
    }

    public RespuestaJson revertirAplicacionCredito(PeticionApi contexto) throws Exception {
        UUID id = identificador(contexto.parametro("id"));
        AnulacionRequest solicitud = leer(contexto, AnulacionRequest.class);
        try {
            return RespuestaJson.ok(SesionUsuario.ejecutarComo(
                    contexto.sesion().comoUsuario(),
                    () -> servicio.revertirAplicacionCredito(id, solicitud.motivo())));
        } catch (ConflictoDatosException e) {
            throw ExcepcionApi.conflicto(e.getMessage());
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
    }

    private static <T> T leer(PeticionApi contexto, Class<T> tipo) throws Exception {
        return Json.leer(contexto.leerCuerpo(), tipo);
    }

    private <T> T enSesion(PeticionApi contexto, Supplier<T> operacion) {
        return SesionUsuario.ejecutarComo(contexto.sesion().comoUsuario(),
                () -> servicio.enTransaccion(operacion));
    }

    private static UUID identificador(String valor) {
        try {
            return UUID.fromString(valor);
        } catch (NullPointerException | IllegalArgumentException e) {
            throw ExcepcionApi.solicitudInvalida("El identificador no es válido.");
        }
    }

    private static int pagina(String valor) {
        if (valor == null || valor.isBlank()) return 1;
        try {
            int numero = Integer.parseInt(valor.strip());
            if (numero < 1 || numero > ServicioPagos.PAGINA_MAXIMA) throw new NumberFormatException();
            return numero;
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida("La página debe ser un entero entre 1 y "
                    + ServicioPagos.PAGINA_MAXIMA + ".");
        }
    }

    private static int tamano(String valor) {
        if (valor == null || valor.isBlank()) return ServicioPagos.TAMANO_PAGINA_PREDETERMINADO;
        try {
            int numero = Integer.parseInt(valor.strip());
            if (numero < 1 || numero > ServicioPagos.TAMANO_PAGINA_MAXIMO) {
                throw new NumberFormatException();
            }
            return numero;
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida("El tamaño debe ser un entero entre 1 y "
                    + ServicioPagos.TAMANO_PAGINA_MAXIMO + ".");
        }
    }

    private static long numeroRecibo(String valor) {
        try {
            long numero = Long.parseLong(valor);
            if (numero <= 0) throw new NumberFormatException();
            return numero;
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "El número de recibo debe ser un entero positivo.");
        }
    }

    private static LocalDate fechaOpcional(String valor) {
        if (valor == null || valor.isBlank()) return null;
        try {
            return LocalDate.parse(valor.strip());
        } catch (DateTimeParseException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "La fecha debe tener el formato AAAA-MM-DD.");
        }
    }

    private static UUID identificadorOpcional(String valor) {
        if (valor == null || valor.isBlank()) return null;
        return identificador(valor.strip());
    }

    private static YearMonth periodoOpcional(String valor) {
        if (valor == null || valor.isBlank()) return null;
        try {
            return YearMonth.parse(valor.strip());
        } catch (DateTimeParseException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "El período debe tener el formato AAAA-MM.");
        }
    }
}
