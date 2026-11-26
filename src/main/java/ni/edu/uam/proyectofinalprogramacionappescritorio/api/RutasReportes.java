package ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ExcepcionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.Json;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.PeticionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.RespuestaJson;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.indicadores.dto.MetricasResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.indicadores.dto.TasaResumenResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.indicadores.dto.TotalMonedaResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.ServicioPagos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CargoListaResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.dto.DocumentoReporteResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.dto.GenerarReporteRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.dto.ReciboBusquedaItemResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.dto.TasaResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.DocumentoReporte;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.MetricasDashboardDTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.ResumenTasaDashboardDTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.TotalMonedaDTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Contrato;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Inquilino;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Pago;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Recibo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.TipoCambio;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Unidad;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.DashboardService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.Permiso;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.PermisoService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.RelojService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.ReporteService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.TipoCambioService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.PatronLike;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.RenderizadorVistaPreviaReporte;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Rutas HTTP para generación, previsualización PNG, exportación PDF/XLSX y búsqueda de recibos. */
public final class RutasReportes {
    private final HibernateTransactions tx;
    private final ReporteService reportes;
    private final DashboardService dashboard;
    private final ServicioPagos pagosApi;
    private final TipoCambioService tasas;
    private final AlmacenDocumentosReporte almacen;
    private final PermisoService permisos = new PermisoService();

    public RutasReportes(HibernateTransactions tx,
                         ReporteService reportes,
                         DashboardService dashboard,
                         ServicioPagos pagosApi,
                         TipoCambioService tasas,
                         AlmacenDocumentosReporte almacen) {
        this.tx = Objects.requireNonNull(tx);
        this.reportes = Objects.requireNonNull(reportes);
        this.dashboard = Objects.requireNonNull(dashboard);
        this.pagosApi = Objects.requireNonNull(pagosApi);
        this.tasas = Objects.requireNonNull(tasas);
        this.almacen = Objects.requireNonNull(almacen);
    }

    public RespuestaJson generar(PeticionApi contexto) throws Exception {
        GenerarReporteRequest req = Json.leer(contexto.leerCuerpo(), GenerarReporteRequest.class);
        if (req.tipo() == null || req.tipo().isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("Selecciona el tipo de documento a generar.");
        }
        String tipo = req.tipo().strip().toUpperCase(Locale.ROOT);
        long usuarioId = contexto.sesion().usuarioId();
        return RespuestaJson.creado(SesionUsuario.ejecutarComo(contexto.sesion().comoUsuario(), () -> {
            DocumentoReporte doc;
            try {
                doc = generarDocumento(tipo, req);
            } catch (IllegalArgumentException e) {
                throw ExcepcionApi.entidadNoProcesable(e.getMessage());
            }
            String docId = almacen.guardar(usuarioId, doc);
            int totalPaginas = RenderizadorVistaPreviaReporte.totalPaginas(doc.jasperPrint());
            int anchoPagina = Math.max(1, doc.jasperPrint().getPageWidth());
            return new DocumentoReporteResponse(
                    docId,
                    doc.titulo(),
                    doc.nombreArchivoSugerido(),
                    doc.admiteXlsx() ? doc.nombreArchivoXlsxSugerido() : null,
                    doc.admiteXlsx(),
                    totalPaginas,
                    anchoPagina);
        }));
    }

    public byte[] paginaPng(PeticionApi contexto) {
        String id = contexto.parametro("id");
        int indice = enteroNoNegativo(contexto.parametro("indice"), "indice");
        float escala = escalaOpcional(contexto.consulta("escala"));
        DocumentoReporte doc = almacen.obtener(contexto.sesion().usuarioId(), id);
        int total = RenderizadorVistaPreviaReporte.totalPaginas(doc.jasperPrint());
        if (indice >= total) {
            throw ExcepcionApi.solicitudInvalida("El índice de página está fuera de rango.");
        }
        return RenderizadorVistaPreviaReporte.renderizarPaginaPng(doc.jasperPrint(), indice, escala);
    }

    public byte[] pdf(PeticionApi contexto) {
        DocumentoReporte doc = almacen.obtener(contexto.sesion().usuarioId(), contexto.parametro("id"));
        return reportes.exportarPdf(doc.jasperPrint());
    }

    public byte[] xlsx(PeticionApi contexto) {
        DocumentoReporte doc = almacen.obtener(contexto.sesion().usuarioId(), contexto.parametro("id"));
        if (!doc.admiteXlsx()) {
            throw ExcepcionApi.entidadNoProcesable("Este documento solo admite exportación a PDF.");
        }
        return reportes.exportarXlsx(doc);
    }

    public void eliminarDocumento(PeticionApi contexto) {
        almacen.eliminar(contexto.sesion().usuarioId(), contexto.parametro("id"));
    }

    public RespuestaJson buscarRecibos(PeticionApi contexto) {
        Long numero = enteroPositivoOpcional(contexto.consulta("numero"), "numero");
        String texto = contexto.consulta("texto");
        String textoLimpio = texto == null || texto.isBlank() ? null : texto.strip();
        if (textoLimpio != null && textoLimpio.matches("#\\d+")) {
            textoLimpio = textoLimpio.substring(1);
        }
        String criterio = textoLimpio == null
                ? null : PatronLike.contieneLiteral(textoLimpio.toLowerCase(Locale.ROOT));
        List<ReciboBusquedaItemResponse> resultados = SesionUsuario.ejecutarComo(
                contexto.sesion().comoUsuario(),
                () -> tx.ejecutar(session -> {
                    permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
                    StringBuilder hql = new StringBuilder("""
                            select r, c from Recibo r
                            join fetch r.pago p
                            join p.contrato c
                            join fetch c.unidad u
                            join fetch u.propiedad
                            join fetch c.inquilino i
                            """);
                    StringBuilder where = new StringBuilder();
                    Map<String, Object> params = new LinkedHashMap<>();
                    if (numero != null) {
                        where.append("r.numero = :numero");
                        params.put("numero", numero);
                    }
                    if (criterio != null) {
                        if (!where.isEmpty()) where.append(" and ");
                        where.append("""
                                (lower(r.contratoInfo) like :texto escape '!'
                                 or lower(coalesce(p.referencia, '')) like :texto escape '!'
                                 or lower(p.metodo) like :texto escape '!'
                                 or lower(i.nombre) like :texto escape '!'
                                 or cast(r.numero as string) like :texto escape '!')
                                """);
                        params.put("texto", criterio);
                    }
                    if (!where.isEmpty()) hql.append(" where ").append(where);
                    hql.append(" order by r.numero desc");

                    var query = session.createQuery(hql.toString(), Object[].class);
                    params.forEach(query::setParameter);
                    query.setMaxResults(100);
                    return query.getResultList().stream().map(fila -> {
                        Recibo r = (Recibo) fila[0];
                        Contrato c = (Contrato) fila[1];
                        Pago p = r.getPago();
                        return new ReciboBusquedaItemResponse(
                                p.getId().toString(),
                                r.getNumero(),
                                p.getFechaPago().toString(),
                                c.getId().toString(),
                                c.getUnidadInfo(),
                                c.getInquilinoNombre(),
                                p.getMonedaOriginal(),
                                p.getMontoOriginal().setScale(2, RoundingMode.HALF_EVEN).toPlainString(),
                                "Anulado".equalsIgnoreCase(p.getEstado()));
                    }).toList();
                }));
        return RespuestaJson.ok(resultados);
    }

    private DocumentoReporte generarDocumento(String tipo, GenerarReporteRequest req) {
        return switch (tipo) {
            case "ESTADO_CUENTA", "REP_02" -> reportes.generarDocumentoEstadoCuenta(
                    uuidRequerido(req.contratoId(), "contratoId"),
                    fechaOpcional(req.fechaCorte(), "fechaCorte"));
            case "CARTERA_VENCIDA", "REP_03" -> reportes.generarDocumentoCarteraVencida(
                    fechaOpcional(req.fechaCorte(), "fechaCorte"),
                    uuidOpcional(req.propiedadId(), "propiedadId"),
                    uuidOpcional(req.contratoId(), "contratoId"),
                    limpiarOpcional(req.moneda()));
            case "INGRESOS_GASTOS", "REP_04" -> reportes.generarDocumentoIngresosYGastos(
                    fechaOpcional(req.desde(), "desde"),
                    fechaOpcional(req.hasta(), "hasta"),
                    uuidOpcional(req.propiedadId(), "propiedadId"),
                    limpiarOpcional(req.moneda()));
            case "OCUPACION", "REP_05" -> reportes.generarDocumentoOcupacion(
                    uuidOpcional(req.propiedadId(), "propiedadId"),
                    limpiarOpcional(req.tipoUnidad()));
            case "CONTRATOS_POR_VENCER", "REP_06" -> reportes.generarDocumentoContratosPorVencer(
                    fechaOpcional(req.fechaCorte(), "fechaCorte"),
                    req.umbralDias(),
                    uuidOpcional(req.propiedadId(), "propiedadId"),
                    limpiarOpcional(req.moneda()));
            case "HISTORIAL_PAGOS", "REP_07" -> reportes.generarDocumentoHistorialPagos(
                    uuidOpcional(req.inquilinoId(), "inquilinoId"),
                    uuidOpcional(req.contratoId(), "contratoId"),
                    fechaOpcional(req.desde(), "desde"),
                    fechaOpcional(req.hasta(), "hasta"),
                    limpiarOpcional(req.moneda()));
            case "LIQUIDACION_GARANTIAS", "REP_08" -> reportes.generarDocumentoLiquidacionGarantias(
                    uuidOpcional(req.contratoId(), "contratoId"),
                    fechaOpcional(req.fechaCorte(), "fechaCorte"),
                    limpiarOpcional(req.moneda()));
            case "MANTENIMIENTO", "REP_09" -> reportes.generarDocumentoMantenimiento(
                    uuidOpcional(req.propiedadId(), "propiedadId"),
                    uuidOpcional(req.unidadId(), "unidadId"),
                    fechaOpcional(req.desde(), "desde"),
                    fechaOpcional(req.hasta(), "hasta"),
                    limpiarOpcional(req.estado()),
                    limpiarOpcional(req.prioridad()),
                    limpiarOpcional(req.moneda()));
            case "TASAS_UTILIZADAS", "REP_10" -> reportes.generarDocumentoTasasUtilizadas(
                    fechaOpcional(req.desde(), "desde"),
                    fechaOpcional(req.hasta(), "hasta"),
                    limpiarOpcional(req.origenTasa()));
            case "RECIBO", "REP_01" -> generarRecibo(req);
            case "DASHBOARD_RESUMEN" -> generarDashboardResumen(req.periodo());
            case "PROPIEDADES_UNIDADES" -> reportes.generarDocumentoPropiedades();
            case "UNIDADES_CATALOGO" -> generarUnidadesCatalogo(req);
            case "INQUILINOS_CATALOGO" -> generarInquilinosCatalogo(req);
            case "CONTRATOS_OCUPACION" -> generarContratosOcupacion(req);
            case "GARANTIAS_DEPOSITOS" -> reportes.generarDocumentoGarantias();
            case "CARGOS_CARTERA" -> generarCargosCartera(req.texto());
            case "PAGOS_TABLA" -> generarPagosTabla(req.texto());
            case "TASAS_CATALOGO" -> generarTasasCatalogo(req);
            default -> throw ExcepcionApi.entidadNoProcesable("Tipo de reporte no reconocido: " + tipo);
        };
    }

    private DocumentoReporte generarRecibo(GenerarReporteRequest req) {
        UUID pagoId = uuidOpcional(req.pagoId(), "pagoId");
        if (pagoId == null && req.numeroRecibo() != null) {
            long num = req.numeroRecibo();
            if (num <= 0) throw ExcepcionApi.solicitudInvalida("El número de recibo debe ser positivo.");
            pagoId = tx.ejecutar(session -> {
                permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
                return session.createQuery(
                                "select r.pago.id from Recibo r where r.numero = :numero", UUID.class)
                        .setParameter("numero", num)
                        .uniqueResultOptional()
                        .orElseThrow(ExcepcionApi::noEncontrado);
            });
        }
        if (pagoId == null) {
            throw ExcepcionApi.entidadNoProcesable("Indica el pago o número de recibo a generar.");
        }
        return reportes.generarDocumentoRecibo(pagoId);
    }

    private DocumentoReporte generarDashboardResumen(String rawPeriodo) {
        YearMonth periodo = null;
        if (rawPeriodo != null && !rawPeriodo.isBlank()) {
            try {
                periodo = YearMonth.parse(rawPeriodo.strip());
            } catch (DateTimeParseException e) {
                throw ExcepcionApi.solicitudInvalida("El período debe usar el formato AAAA-MM.");
            }
        }
        MetricasDashboardDTO datos = dashboard.obtenerMetricas(periodo);
        MetricasResponse metricas = new MetricasResponse(
                datos.propiedades(),
                datos.unidades(),
                datos.unidadesActivas(),
                datos.unidadesOcupadas(),
                decimal(datos.porcentajeOcupacion()),
                datos.instanteGeneracion(),
                datos.periodo(),
                datos.inquilinos(),
                datos.contratosVigentes(),
                datos.contratosPorVencer(),
                datos.contratosVencidos(),
                convertirTotales(datos.cargosPendientes()),
                convertirTotales(datos.principalPendiente()),
                convertirTotales(datos.moraExigible()),
                convertirTotales(datos.pagosRegistrados()),
                convertirTasa(datos.tasaDisponible()));
        return reportes.generarDocumentoResumenDashboard(metricas);
    }

    private DocumentoReporte generarUnidadesCatalogo(GenerarReporteRequest req) {
        UUID propiedadId = uuidOpcional(req.propiedadId(), "propiedadId");
        String estado = limpiarOpcional(req.estado());
        String tipoUnidad = limpiarOpcional(req.tipoUnidad());
        String criterio = criterioOpcional(req.texto());
        List<Unidad> lista = tx.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
            StringBuilder where = new StringBuilder();
            Map<String, Object> params = new LinkedHashMap<>();
            if (propiedadId != null) {
                where.append("u.propiedadId = :propiedadId");
                params.put("propiedadId", propiedadId);
            }
            if (estado != null) {
                if (!where.isEmpty()) where.append(" and ");
                where.append("u.estado = :estado");
                params.put("estado", estado);
            }
            if (tipoUnidad != null) {
                if (!where.isEmpty()) where.append(" and ");
                where.append("u.tipo = :tipo");
                params.put("tipo", tipoUnidad);
            }
            if (criterio != null) {
                if (!where.isEmpty()) where.append(" and ");
                where.append("(lower(u.codigo) like :texto escape '!' or lower(coalesce(u.descripcion,'')) like :texto escape '!')");
                params.put("texto", criterio);
            }
            String hql = "select u from Unidad u join fetch u.propiedad"
                    + (where.isEmpty() ? "" : " where " + where) + " order by u.codigo";
            var query = session.createQuery(hql, Unidad.class);
            params.forEach(query::setParameter);
            return query.getResultList();
        });
        return reportes.generarDocumentoUnidades(lista);
    }

    private DocumentoReporte generarInquilinosCatalogo(GenerarReporteRequest req) {
        Boolean activo = req.activo();
        String criterio = criterioOpcional(req.texto());
        List<Inquilino> lista = tx.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
            StringBuilder where = new StringBuilder();
            Map<String, Object> params = new LinkedHashMap<>();
            if (activo != null) {
                where.append("i.activo = :activo");
                params.put("activo", activo);
            }
            if (criterio != null) {
                if (!where.isEmpty()) where.append(" and ");
                where.append("(lower(i.nombre) like :texto escape '!' or lower(coalesce(i.identificacion,'')) like :texto escape '!' or lower(coalesce(i.correo,'')) like :texto escape '!')");
                params.put("texto", criterio);
            }
            String hql = "select i from Inquilino i"
                    + (where.isEmpty() ? "" : " where " + where) + " order by i.nombre";
            var query = session.createQuery(hql, Inquilino.class);
            params.forEach(query::setParameter);
            return query.getResultList();
        });
        return reportes.generarDocumentoInquilinos(lista);
    }

    private DocumentoReporte generarContratosOcupacion(GenerarReporteRequest req) {
        String estado = limpiarOpcional(req.estado());
        UUID unidadId = uuidOpcional(req.unidadId(), "unidadId");
        UUID inquilinoId = uuidOpcional(req.inquilinoId(), "inquilinoId");
        List<Contrato> lista = tx.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
            StringBuilder where = new StringBuilder();
            Map<String, Object> params = new LinkedHashMap<>();
            if (estado != null) {
                where.append("c.estado = :estado");
                params.put("estado", estado);
            }
            if (unidadId != null) {
                if (!where.isEmpty()) where.append(" and ");
                where.append("c.unidadId = :unidadId");
                params.put("unidadId", unidadId);
            }
            if (inquilinoId != null) {
                if (!where.isEmpty()) where.append(" and ");
                where.append("c.inquilinoId = :inquilinoId");
                params.put("inquilinoId", inquilinoId);
            }
            String hql = "select c from Contrato c join fetch c.unidad u join fetch u.propiedad join fetch c.inquilino"
                    + (where.isEmpty() ? "" : " where " + where) + " order by c.inicio desc";
            var query = session.createQuery(hql, Contrato.class);
            params.forEach(query::setParameter);
            return query.getResultList();
        });
        return reportes.generarDocumentoContratosOcupacion(lista);
    }

    private DocumentoReporte generarCargosCartera(String texto) {
        tx.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
            return null;
        });
        List<CargoListaResponse> todos = new ArrayList<>();
        for (int pagina = 1; ; pagina++) {
            var res = pagosApi.listarCargos(pagina, ServicioPagos.TAMANO_PAGINA_MAXIMO, texto);
            todos.addAll(res.elementos());
            if (res.elementos().isEmpty() || (long) pagina * ServicioPagos.TAMANO_PAGINA_MAXIMO >= res.total()) {
                break;
            }
        }
        return reportes.generarDocumentoCargosCarteraDesdeLista(todos);
    }

    private DocumentoReporte generarPagosTabla(String texto) {
        String criterio = criterioOpcional(texto);
        List<Pago> lista = tx.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
            String hql = """
                    select p from Pago p
                    join fetch p.contrato c
                    join fetch c.unidad u
                    join fetch u.propiedad
                    join fetch c.inquilino i
                    """ + (criterio == null ? "" : """
                    where lower(coalesce(p.referencia, '')) like :texto escape '!'
                       or lower(p.metodo) like :texto escape '!'
                       or lower(i.nombre) like :texto escape '!'
                       or lower(u.codigo) like :texto escape '!'
                    """) + " order by p.fechaPago desc, p.id desc";
            var query = session.createQuery(hql, Pago.class);
            if (criterio != null) query.setParameter("texto", criterio);
            return query.getResultList();
        });
        return reportes.generarDocumentoPagos(lista);
    }

    private DocumentoReporte generarTasasCatalogo(GenerarReporteRequest req) {
        LocalDate desde = fechaOpcional(req.desde(), "desde");
        LocalDate hasta = fechaOpcional(req.hasta(), "hasta");
        if (desde != null && hasta != null && hasta.isBefore(desde)) {
            throw ExcepcionApi.entidadNoProcesable("La fecha final no puede ser anterior a la fecha inicial.");
        }
        List<TipoCambio> encontradas;
        if (desde == null && hasta == null) {
            encontradas = tasas.listar(null, null, TipoCambioService.LIMITE_MAXIMO);
        } else {
            encontradas = tx.ejecutar(session -> {
                permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
                StringBuilder hql = new StringBuilder(
                        "select t from TipoCambio t left join fetch t.autorizadoPor where 1 = 1");
                if (desde != null) hql.append(" and t.fecha >= :desde");
                if (hasta != null) hql.append(" and t.fecha <= :hasta");
                hql.append(" order by t.fecha desc, t.registradoEn desc");
                var query = session.createQuery(hql.toString(), TipoCambio.class)
                        .setMaxResults(TipoCambioService.LIMITE_MAXIMO);
                if (desde != null) query.setParameter("desde", desde);
                if (hasta != null) query.setParameter("hasta", hasta);
                return query.getResultList();
            });
        }
        List<TasaResponse> lista = encontradas.stream()
                .map(t -> new TasaResponse(
                        t.getId().toString(),
                        t.getFecha().toString(),
                        t.getNioPorUsd().toPlainString(),
                        t.getFuente(),
                        RelojService.presentar(t.getRegistradoEn()),
                        t.isAutorizada(),
                        t.getAutorizadoPor() == null ? null : t.getAutorizadoPor().toString(),
                        t.getAutorizadoPorNombre(),
                        t.getMotivo()))
                .toList();
        return reportes.generarDocumentoTasasCambio(lista);
    }

    private static List<TotalMonedaResponse> convertirTotales(List<TotalMonedaDTO> totales) {
        return totales.stream()
                .map(total -> new TotalMonedaResponse(total.moneda(), total.cantidad(), decimal(total.total())))
                .toList();
    }

    private static TasaResumenResponse convertirTasa(ResumenTasaDashboardDTO tasa) {
        if (tasa == null || !tasa.disponible()) return TasaResumenResponse.sinTasa();
        return new TasaResumenResponse(
                true, tasa.estado(),
                tasa.valor() == null ? null : tasa.valor().setScale(8, RoundingMode.HALF_EVEN).toPlainString(),
                tasa.origen(),
                tasa.fechaEfectiva() == null ? null : tasa.fechaEfectiva().toString(),
                tasa.antiguedadSegundos(), tasa.autorizadaParaPagos());
    }

    private static String decimal(BigDecimal valor) {
        return (valor == null ? BigDecimal.ZERO : valor).setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }

    private static String criterioOpcional(String texto) {
        return texto == null || texto.isBlank()
                ? null : PatronLike.contieneLiteral(texto.strip().toLowerCase(Locale.ROOT));
    }

    private static String limpiarOpcional(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }

    private static UUID uuidOpcional(String raw, String campo) {
        if (raw == null || raw.isBlank()) return null;
        return uuidRequerido(raw, campo);
    }

    private static UUID uuidRequerido(String raw, String campo) {
        if (raw == null || raw.isBlank()) {
            throw ExcepcionApi.entidadNoProcesable("El campo " + campo + " es obligatorio.");
        }
        try {
            return UUID.fromString(raw.strip());
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.solicitudInvalida("El campo " + campo + " no es un identificador válido.");
        }
    }

    private static LocalDate fechaOpcional(String raw, String campo) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException e) {
            throw ExcepcionApi.solicitudInvalida("El campo " + campo + " debe tener el formato AAAA-MM-DD.");
        }
    }

    private static int enteroNoNegativo(String raw, String campo) {
        try {
            int n = Integer.parseInt(raw.strip());
            if (n < 0) throw new NumberFormatException();
            return n;
        } catch (NullPointerException | NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida("El parámetro " + campo + " debe ser un entero no negativo.");
        }
    }

    private static Long enteroPositivoOpcional(String raw, String campo) {
        if (raw == null || raw.isBlank()) return null;
        try {
            long n = Long.parseLong(raw.strip());
            if (n <= 0) throw new NumberFormatException();
            return n;
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida("El parámetro " + campo + " debe ser un entero positivo.");
        }
    }

    private static float escalaOpcional(String raw) {
        if (raw == null || raw.isBlank()) return RenderizadorVistaPreviaReporte.ZOOM_INICIAL;
        try {
            return RenderizadorVistaPreviaReporte.acotarZoom(Float.parseFloat(raw.strip()));
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida("El parámetro escala debe ser numérico.");
        }
    }
}
