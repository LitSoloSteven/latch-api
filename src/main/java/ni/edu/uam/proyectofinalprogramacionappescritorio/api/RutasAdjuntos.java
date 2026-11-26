package ni.edu.uam.proyectofinalprogramacionappescritorio.api.adjuntos;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.adjuntos.dto.DocumentoAdjuntoResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ExcepcionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.PeticionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.RespuestaJson;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.DocumentoAdjuntoDTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AdjuntoService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.RelojService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Rutas HTTP para gestión de archivos adjuntos y logotipo del emisor (≤ 5 MiB). */
public final class RutasAdjuntos {
    public static final String ENTIDAD_UNIDAD_FOTO = "UNIDAD_FOTO";
    public static final String ENTIDAD_INQUILINO_DOC = "INQUILINO_DOC";
    public static final String ENTIDAD_CONTRATO_PDF = "CONTRATO_PDF";
    public static final String ENTIDAD_PROPIEDAD_DOC = "PROPIEDAD_DOC";
    public static final String ENTIDAD_EMISOR_LOGO = "EMISOR_LOGO";

    private final AdjuntoService adjuntos;

    public RutasAdjuntos(AdjuntoService adjuntos) {
        this.adjuntos = Objects.requireNonNull(adjuntos);
    }

    public RespuestaJson listar(PeticionApi contexto) {
        String entidad = normalizarEntidad(contexto.consulta("entidad"));
        UUID entidadId = uuidOpcional(contexto.consulta("entidadId"), "entidadId");
        return RespuestaJson.ok(SesionUsuario.ejecutarComo(contexto.sesion().comoUsuario(), () -> {
            SesionUsuario identidad = SesionUsuario.getActual();
            try {
                List<DocumentoAdjuntoDTO> lista = switch (entidad) {
                    case ENTIDAD_UNIDAD_FOTO -> adjuntos.obtenerFotoUnidad(
                            identidad, requerirEntidadId(entidadId)).stream().toList();
                    case ENTIDAD_INQUILINO_DOC -> adjuntos.listarPorInquilino(
                            identidad, requerirEntidadId(entidadId));
                    case ENTIDAD_CONTRATO_PDF -> adjuntos.listarPorContrato(
                            identidad, requerirEntidadId(entidadId));
                    case ENTIDAD_PROPIEDAD_DOC -> adjuntos.listarPorPropiedad(
                            identidad, requerirEntidadId(entidadId));
                    case ENTIDAD_EMISOR_LOGO -> adjuntos.obtenerLogotipoVigente(identidad).stream().toList();
                    default -> throw ExcepcionApi.entidadNoProcesable("Tipo de entidad de adjunto no válido.");
                };
                return lista.stream().map(RutasAdjuntos::aDto).toList();
            } catch (IllegalArgumentException e) {
                throw ExcepcionApi.entidadNoProcesable(e.getMessage());
            }
        }));
    }

    public RespuestaJson subir(PeticionApi contexto) throws Exception {
        byte[] bytes = contexto.leerBinario();
        String entidad = normalizarEntidad(contexto.cabecera("X-Entidad"));
        UUID entidadId = uuidOpcional(contexto.cabecera("X-Entidad-Id"), "X-Entidad-Id");
        String nombre = decodificarNombre(contexto.cabecera("X-Nombre-Archivo"));
        return RespuestaJson.creado(SesionUsuario.ejecutarComo(contexto.sesion().comoUsuario(), () -> {
            SesionUsuario identidad = SesionUsuario.getActual();
            try {
                DocumentoAdjuntoDTO creado = switch (entidad) {
                    case ENTIDAD_UNIDAD_FOTO -> adjuntos.adjuntarFotoUnidad(
                            identidad, requerirEntidadId(entidadId), nombre, bytes);
                    case ENTIDAD_INQUILINO_DOC -> adjuntos.adjuntarDocumentoInquilino(
                            identidad, requerirEntidadId(entidadId), nombre, bytes);
                    case ENTIDAD_CONTRATO_PDF -> adjuntos.adjuntarDocumentoContrato(
                            identidad, requerirEntidadId(entidadId), nombre, bytes);
                    case ENTIDAD_PROPIEDAD_DOC -> adjuntos.adjuntarDocumentoPropiedad(
                            identidad, requerirEntidadId(entidadId), nombre, bytes);
                    case ENTIDAD_EMISOR_LOGO -> adjuntos.adjuntarLogotipoEmisor(identidad, nombre, bytes);
                    default -> throw ExcepcionApi.entidadNoProcesable("Tipo de entidad de adjunto no válido.");
                };
                return aDto(creado);
            } catch (IllegalArgumentException e) {
                throw ExcepcionApi.entidadNoProcesable(e.getMessage());
            }
        }));
    }

    public AdjuntoService.ContenidoAdjunto contenido(PeticionApi contexto) {
        UUID id = uuidRequerido(contexto.parametro("id"), "id");
        return SesionUsuario.ejecutarComo(contexto.sesion().comoUsuario(), () -> {
            try {
                return adjuntos.leerContenidoConMeta(SesionUsuario.getActual(), id);
            } catch (IllegalArgumentException e) {
                throw ExcepcionApi.noEncontrado();
            }
        });
    }

    public void desactivar(PeticionApi contexto) {
        UUID id = uuidRequerido(contexto.parametro("id"), "id");
        SesionUsuario.ejecutarComo(contexto.sesion().comoUsuario(), () -> {
            try {
                adjuntos.desactivar(SesionUsuario.getActual(), id);
                return null;
            } catch (IllegalArgumentException e) {
                throw ExcepcionApi.noEncontrado();
            }
        });
    }

    private static DocumentoAdjuntoResponse aDto(DocumentoAdjuntoDTO d) {
        return new DocumentoAdjuntoResponse(
                d.id().toString(),
                d.entidadTipo(),
                d.entidadId() == null ? null : d.entidadId().toString(),
                d.nombreOriginal(),
                d.mime(),
                d.tamanoBytes(),
                d.sha256(),
                d.activo(),
                RelojService.presentar(d.creadoEn()),
                d.creadoPor(),
                d.version());
    }

    private static String normalizarEntidad(String raw) {
        if (raw == null || raw.isBlank()) {
            throw ExcepcionApi.solicitudInvalida("El tipo de entidad de adjunto es obligatorio.");
        }
        return raw.strip().toUpperCase(Locale.ROOT);
    }

    private static UUID requerirEntidadId(UUID id) {
        if (id == null) {
            throw ExcepcionApi.solicitudInvalida("El identificador de la entidad es obligatorio.");
        }
        return id;
    }

    private static UUID uuidOpcional(String raw, String nombre) {
        if (raw == null || raw.isBlank()) return null;
        return uuidRequerido(raw, nombre);
    }

    private static UUID uuidRequerido(String raw, String nombre) {
        try {
            return UUID.fromString(raw.strip());
        } catch (NullPointerException | IllegalArgumentException e) {
            throw ExcepcionApi.solicitudInvalida("El campo " + nombre + " no es un identificador válido.");
        }
    }

    private static String decodificarNombre(String raw) {
        if (raw == null || raw.isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("La cabecera X-Nombre-Archivo es obligatoria.");
        }
        try {
            return URLDecoder.decode(raw.strip().replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.solicitudInvalida("La cabecera X-Nombre-Archivo no es válida.");
        }
    }
}
