package ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.PeticionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ExcepcionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.Json;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.RespuestaJson;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.dto.AutorizarTasaRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.dto.ListaTasasResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.dto.TasaRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.dto.TasaResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.TipoCambio;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.ConflictoDatosException;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.RelojService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.TipoCambioService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * API 2: consulta, registro y autorización de tasas NIO por USD.
 * Las tasas informativas las registra cualquier operador; solo el propietario
 * puede autorizarlas, y la autorización queda auditada.
 */
public final class RutasTasas {
    private final TipoCambioService servicio;
    private final ActualizacionTasaH3 h3;

    public RutasTasas(TipoCambioService servicio, ActualizacionTasaH3 h3) {
        this.servicio = Objects.requireNonNull(servicio);
        this.h3 = Objects.requireNonNull(h3);
    }

    public RespuestaJson referencia(PeticionApi contexto) {
        return RespuestaJson.ok(h3.consultar(contexto.sesion().comoUsuario()));
    }

    public RespuestaJson listar(PeticionApi contexto) {
        LocalDate fecha = fechaOpcional(contexto.consulta("fecha"));
        Boolean autorizada = booleano(contexto.consulta("autorizada"));
        int limite = limite(contexto.consulta("limite"));
        String vista = contexto.consulta("vista");
        if (vista != null && !vista.equals("operativa")) {
            throw ExcepcionApi.solicitudInvalida("La vista de tasas debe ser operativa.");
        }

        ListaTasasResponse respuesta = enSesion(contexto, () -> {
            List<TasaResponse> tasas = servicio.listar(fecha, autorizada, limite, "operativa".equals(vista))
                    .stream().map(RutasTasas::respuesta).toList();
            return new ListaTasasResponse(tasas);
        });
        return RespuestaJson.ok(respuesta);
    }

    public RespuestaJson vigente(PeticionApi contexto) {
        String valor = contexto.consulta("fecha");
        LocalDate fecha = valor == null || valor.isBlank()
                ? servicio.fechaOperativa() : fecha(valor);
        Optional<TipoCambio> tasa = enSesion(contexto, () -> servicio.vigente(fecha));
        return RespuestaJson.ok(respuesta(tasa.orElseThrow(() -> new ExcepcionApi(404,
                "TASA_NO_DISPONIBLE",
                "No hay una tasa autorizada para la fecha indicada."))));
    }

    public RespuestaJson obtener(PeticionApi contexto) {
        UUID id = identificador(contexto.parametro("id"));
        Optional<TipoCambio> tasa = enSesion(contexto, () -> servicio.obtener(id));
        return RespuestaJson.ok(respuesta(tasa.orElseThrow(ExcepcionApi::noEncontrado)));
    }

    public RespuestaJson registrarTasa(PeticionApi contexto) throws Exception {
        TasaRequest solicitud = Json.leer(contexto.leerCuerpo(),
                TasaRequest.class);
        LocalDate fecha = fechaRequerida(solicitud.fecha());
        BigDecimal tasa = decimal(solicitud.tasa());
        if (solicitud.fuente() == null || solicitud.fuente().isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("La fuente de la tasa es obligatoria.");
        }
        try {
            TipoCambio registro = enSesion(contexto,
                    () -> servicio.registrar(fecha, tasa, solicitud.fuente()));
            return RespuestaJson.creado(respuesta(registro));
        } catch (ConflictoDatosException e) {
            throw ExcepcionApi.conflicto(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
    }

    public RespuestaJson editar(PeticionApi contexto) throws Exception {
        UUID id = identificador(contexto.parametro("id"));
        TasaRequest solicitud = Json.leer(contexto.leerCuerpo(), TasaRequest.class);
        LocalDate fecha = fechaRequerida(solicitud.fecha());
        BigDecimal tasa = decimal(solicitud.tasa());
        try {
            var revision = enSesion(contexto, () -> servicio.editar(id, fecha, tasa, solicitud.fuente()));
            return RespuestaJson.creado(respuesta(revision.orElseThrow(ExcepcionApi::noEncontrado)));
        } catch (ConflictoDatosException e) {
            throw ExcepcionApi.conflicto(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
    }

    public RespuestaJson autorizar(PeticionApi contexto) throws Exception {
        UUID id = identificador(contexto.parametro("id"));
        AutorizarTasaRequest solicitud = Json.leer(
                contexto.leerCuerpo(), AutorizarTasaRequest.class);
        if (solicitud.motivo() == null || solicitud.motivo().isBlank()) {
            throw ExcepcionApi.entidadNoProcesable(
                    "El motivo de autorización es obligatorio.");
        }
        try {
            boolean confirmarFueraDeBanda = Boolean.TRUE.equals(
                    solicitud.confirmarFueraDeBanda());
            Optional<TipoCambio> autorizada = enSesion(contexto,
                    () -> servicio.autorizar(id, solicitud.motivo(), confirmarFueraDeBanda));
            return RespuestaJson.ok(respuesta(autorizada.orElseThrow(ExcepcionApi::noEncontrado)));
        } catch (ConflictoDatosException e) {
            if (TipoCambioService.MENSAJE_PROPUESTA_ANTERIOR.equals(e.getMessage())) {
                throw ExcepcionApi.conflicto(e.getMessage());
            }
            throw new ExcepcionApi(409, "ERR-060", TipoCambioService.MENSAJE_TASA_DUPLICADA);
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
    }

    private static <T> T enSesion(PeticionApi contexto, Supplier<T> operacion) {
        return SesionUsuario.ejecutarComo(contexto.sesion().comoUsuario(), operacion);
    }

    private static TasaResponse respuesta(TipoCambio tasa) {
        String motivo = tasa.getMotivo();
        return new TasaResponse(
                tasa.getId().toString(),
                tasa.getFecha().toString(),
                tasa.getNioPorUsd().toPlainString(),
                tasa.getFuente(),
                RelojService.presentar(tasa.getRegistradoEn()),
                tasa.isAutorizada(),
                tasa.getAutorizadoPor() == null ? null : tasa.getAutorizadoPor().toString(),
                tasa.getAutorizadoPorNombre(),
                motivo == null || motivo.isBlank() ? null : motivo);
    }

    private static LocalDate fecha(String valor) {
        try {
            return LocalDate.parse(valor.strip());
        } catch (DateTimeParseException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "La fecha debe tener el formato AAAA-MM-DD.");
        }
    }

    private static LocalDate fechaOpcional(String valor) {
        return valor == null || valor.isBlank() ? null : fecha(valor);
    }

    private static LocalDate fechaRequerida(String valor) {
        if (valor == null || valor.isBlank()) {
            throw ExcepcionApi.solicitudInvalida("La fecha de la tasa es obligatoria.");
        }
        return fecha(valor);
    }

    private static BigDecimal decimal(String valor) {
        if (valor == null || valor.isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("La tasa es obligatoria.");
        }
        try {
            return new BigDecimal(valor.strip());
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida("La tasa debe ser un número decimal.");
        }
    }

    private static Boolean booleano(String valor) {
        if (valor == null || valor.isBlank()) return null;
        if ("true".equalsIgnoreCase(valor.strip())) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(valor.strip())) return Boolean.FALSE;
        throw ExcepcionApi.solicitudInvalida(
                "El parámetro autorizada debe ser true o false.");
    }

    private static int limite(String valor) {
        if (valor == null || valor.isBlank()) return 50;
        try {
            int numero = Integer.parseInt(valor.strip());
            if (numero < 1 || numero > TipoCambioService.LIMITE_MAXIMO) {
                throw new NumberFormatException();
            }
            return numero;
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "El límite debe ser un número entre 1 y " + TipoCambioService.LIMITE_MAXIMO + ".");
        }
    }

    private static UUID identificador(String valor) {
        try {
            return UUID.fromString(valor);
        } catch (NullPointerException | IllegalArgumentException e) {
            throw ExcepcionApi.solicitudInvalida("El identificador no es válido.");
        }
    }
}
