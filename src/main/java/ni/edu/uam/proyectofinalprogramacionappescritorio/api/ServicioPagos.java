package ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ExcepcionApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.Json;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.AplicacionResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.PaginaResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CargoDetalleResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CargoListaResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CargoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CarteraResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.EstadoCuentaResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.PagoDetalleResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.PagoListaResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.PagoRegistroResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.PagoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.PrevisualizacionLoteResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.ReciboResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.ResultadoLoteResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.ResultadoRevisionH2Response;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.CarteraResumenDTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.PrevisualizacionLoteDTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.ReciboDTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.ResultadoLoteDTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.ResultadoRevisionH2DTO;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.AplicacionPago;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Cargo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Contrato;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Garantia;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.MovimientoGarantia;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Pago;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Recibo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.SolicitudIdempotente;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.CobranzaService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.ConflictoDatosException;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.CargoService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.PagoService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.Permiso;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.PermisoService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.RelojService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.contrato.util.ParserMonto;
import org.hibernate.Session;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * API 4: cobranza y pagos. Las escrituras usan una Idempotency-Key persistente
 * y comparten transacción con el pago para que no existan cobros duplicados.
 */
public final class ServicioPagos {
    public static final int TAMANO_PAGINA_MAXIMO = 50;
    public static final int TAMANO_PAGINA_PREDETERMINADO = 50;
    public static final int PAGINA_MAXIMA = 100_000;
    private static final String RECURSO = "PAGOS";
    private static final Set<String> MONEDAS = Set.of("USD", "NIO");
    private static final int MAXIMO_DISTRIBUCIONES = 100;
    private static final Duration RETENCION_IDEMPOTENCIA = Duration.ofDays(30);

    private final HibernateTransactions tx;
    private final PagoService pagos;
    private final CargoService cargos;
    private final CobranzaService cobranza;
    private final PermisoService permisos = new PermisoService();
    private final Clock reloj;

    public ServicioPagos(HibernateTransactions tx) {
        this(tx, Clock.systemUTC());
    }

    public ServicioPagos(HibernateTransactions tx, Clock reloj) {
        this(tx, new PagoService(tx), new CargoService(tx), new CobranzaService(tx), reloj);
    }

    public ServicioPagos(HibernateTransactions tx, PagoService pagos, CargoService cargos) {
        this(tx, pagos, cargos, new CobranzaService(tx), Clock.systemUTC());
    }

    public ServicioPagos(HibernateTransactions tx, PagoService pagos, CargoService cargos,
                         CobranzaService cobranza) {
        this(tx, pagos, cargos, cobranza, Clock.systemUTC());
    }

    public ServicioPagos(HibernateTransactions tx, PagoService pagos, CargoService cargos,
                         Clock reloj) {
        this(tx, pagos, cargos, new CobranzaService(tx), reloj);
    }

    public ServicioPagos(HibernateTransactions tx, PagoService pagos, CargoService cargos,
                         CobranzaService cobranza, Clock reloj) {
        this.tx = Objects.requireNonNull(tx, "Faltan las transacciones de la API.");
        this.pagos = Objects.requireNonNull(pagos, "Falta el servicio de pagos.");
        this.cargos = Objects.requireNonNull(cargos, "Falta el servicio de cargos.");
        this.cobranza = Objects.requireNonNull(cobranza, "Falta el servicio de cobranza.");
        this.reloj = Objects.requireNonNull(reloj, "Falta el reloj de la API.");
    }

    public <T> T enTransaccion(Supplier<T> operacion) {
        Objects.requireNonNull(operacion, "Falta la operación de la API.");
        return tx.ejecutar(session -> operacion.get());
    }

    public PagoService pagoService() { return pagos; }
    public CargoService cargoService() { return cargos; }
    public CobranzaService cobranzaService() { return cobranza; }

    public PaginaResponse<PagoListaResponse> listarPagos(int pagina, int tamano, String texto) {
        validarPaginacion(pagina, tamano);
        PaginaResponse<Pago> resultados = pagos.listarTodos(pagina, tamano, texto);
        return new PaginaResponse<>(pagina, tamano, resultados.total(), resultados.elementos().stream()
                .map(pago -> new PagoListaResponse(pago.getId().toString(),
                        pago.getContratoId().toString(), pago.getContratoInfo(), pago.getFechaPago().toString(),
                        pago.getMontoOriginal().toPlainString(), pago.getMonedaOriginal(), pago.getMontoFormateado(),
                        pago.getMetodo(), pago.getReferencia(), pago.getEstado()))
                .toList());
    }

    public PaginaResponse<CargoListaResponse> listarCargos(int pagina, int tamano, String texto) {
        validarPaginacion(pagina, tamano);
        PaginaResponse<Cargo> resultados = cargos.listarTodos(pagina, tamano, texto);
        return new PaginaResponse<>(pagina, tamano, resultados.total(), resultados.elementos().stream()
                .map(cargo -> new CargoListaResponse(cargo.getId().toString(),
                        cargo.getContratoId().toString(), cargo.getContratoInfo(), cargo.getTipo(),
                        cargo.getConcepto(), cargo.getPeriodo().toString(), cargo.getFechaEmision().toString(),
                        cargo.getVenceEl().toString(), cargo.getImporte().toPlainString(), cargo.getImporteFormateado(),
                        cargo.getEstado()))
                .toList());
    }

    public CargoDetalleResponse obtenerCargo(UUID id) {
        Objects.requireNonNull(id, "Falta el identificador del cargo.");
        CargoDetalleResponse detalle = tx.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.OPERAR_ALQUILERES);
            Cargo cargo = session.createQuery("""
                            select c from Cargo c
                            join fetch c.contrato con
                            join fetch con.inquilino
                            join fetch con.unidad u
                            join fetch u.propiedad
                            where c.id = :id
                            """, Cargo.class)
                    .setParameter("id", id)
                    .uniqueResult();
            if (cargo == null) return null;
            BigDecimal aplicado = session.createQuery("""
                            select coalesce(sum(a.monto), 0)
                            from AplicacionPago a left join Pago p on a.pagoId = p.id
                            where a.cargoId = :cargoId
                              and a.revertidaEn is null
                              and (a.pagoId is null or p.estado <> :anulado)
                            """, BigDecimal.class)
                    .setParameter("cargoId", id)
                    .setParameter("anulado", "Anulado")
                    .getSingleResult();
            LocalDate hoy = new RelojService().leer(session).fecha();
            cargo.establecerEstadoDerivado(aplicado, hoy);
            BigDecimal saldo = cargo.saldoPendiente(aplicado);
            return new CargoDetalleResponse(
                    cargo.getId().toString(),
                    cargo.getVersion(),
                    cargo.getContratoId().toString(),
                    cargo.getContratoInfo(),
                    cargo.getMonedaContrato(),
                    cargo.getTipo(),
                    cargo.getPeriodo().toString(),
                    cargo.getFechaEmision().toString(),
                    cargo.getVenceEl().toString(),
                    decimal(cargo.getImporte()),
                    decimal(saldo),
                    cargo.getConcepto(),
                    cargo.getEstado());
        });
        if (detalle == null) throw ExcepcionApi.noEncontrado();
        return detalle;
    }

    public CargoDetalleResponse crearCargo(CargoRequest solicitud) {
        CargoService.Solicitud comando = validarCargo(null, 0L, solicitud);
        UUID id = ejecutarCargo(() -> cargos.guardar(comando));
        return obtenerCargo(id);
    }

    public CargoDetalleResponse actualizarCargo(UUID id, long version, CargoRequest solicitud) {
        obtenerCargo(id);
        CargoService.Solicitud comando = validarCargo(id, version, solicitud);
        ejecutarCargo(() -> cargos.guardar(comando));
        return obtenerCargo(id);
    }

    private CargoService.Solicitud validarCargo(UUID id, long version, CargoRequest solicitud) {
        if (solicitud == null) {
            throw ExcepcionApi.entidadNoProcesable("Los datos del cargo son obligatorios.");
        }
        UUID contratoId = uuid(solicitud.contratoId(), "contratoId");
        String tipo = textoRequerido(solicitud.tipo(), "tipo", 24);
        LocalDate periodo = parsearPeriodoCargo(solicitud.periodo());
        LocalDate fechaEmision = fecha(solicitud.fechaEmision(), "fechaEmision");
        LocalDate venceEl = fecha(solicitud.venceEl(), "venceEl");
        BigDecimal importe = monto(solicitud.importe(), "importe");
        String concepto = textoRequerido(solicitud.concepto(), "concepto", 300);
        String estado = textoOpcional(solicitud.estado(), "estado", 24);
        if (estado == null) estado = "Pendiente";
        return new CargoService.Solicitud(
                id, version, contratoId, tipo, periodo, fechaEmision, venceEl, importe, concepto, estado);
    }

    private static LocalDate parsearPeriodoCargo(String valor) {
        String limpio = textoRequerido(valor, "periodo", 10);
        if (limpio.length() == 7) {
            try {
                return YearMonth.parse(limpio).atDay(1);
            } catch (DateTimeParseException e) {
                throw ExcepcionApi.solicitudInvalida("El campo periodo debe usar AAAA-MM o AAAA-MM-DD.");
            }
        }
        return fecha(limpio, "periodo");
    }

    private static UUID ejecutarCargo(OperacionCargo operacion) {
        try {
            return operacion.ejecutar();
        } catch (ConflictoDatosException e) {
            throw ExcepcionApi.conflicto(e.getMessage());
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        } catch (SQLException e) {
            throw ExcepcionApi.interno();
        }
    }

    @FunctionalInterface
    private interface OperacionCargo {
        UUID ejecutar() throws SQLException;
    }

    private static void validarPaginacion(int pagina, int tamano) {
        if (pagina < 1 || pagina > PAGINA_MAXIMA) {
            throw ExcepcionApi.solicitudInvalida("La página debe ser un entero entre 1 y "
                    + PAGINA_MAXIMA + ".");
        }
        if (tamano < 1 || tamano > TAMANO_PAGINA_MAXIMO) {
            throw ExcepcionApi.solicitudInvalida("El tamaño debe ser un entero entre 1 y "
                    + TAMANO_PAGINA_MAXIMO + ".");
        }
    }

    public PagoRegistroResponse registrar(String clave, PagoRequest solicitud) {
        String idempotencyKey = claveUuid(clave);
        DatosPago datos = validar(solicitud);
        String huella = huella(datos);
        try {
            return tx.ejecutar(session -> {
                limpiarSolicitudesExpiradas(session);
                return registrarEnSesion(session, idempotencyKey, huella, datos);
            });
        } catch (ConflictoDatosException e) {
            // Otra petición pudo insertar la misma clave en paralelo. Si ya
            // terminó, se repite su respuesta; si no coincide, se conserva 409.
            PagoRegistroResponse repetida = buscarRepeticion(idempotencyKey, huella);
            if (repetida != null) return repetida;
            throw e;
        }
    }

    /**
     * Conserva las respuestas de idempotencia durante 30 días desde su
     * finalización. Solo elimina solicitudes completadas; EN_PROCESO se
     * conserva para no invalidar una operación que pudiera seguir activa.
     */
    public int limpiarSolicitudesExpiradas() {
        return tx.ejecutar(this::limpiarSolicitudesExpiradas);
    }

    private int limpiarSolicitudesExpiradas(Session session) {
        Instant limite = reloj.instant().minus(RETENCION_IDEMPOTENCIA);
        return session.createNativeMutationQuery("""
                        delete from solicitud_idempotente
                        where estado = :estado and completado_en < :limite
                        """)
                .setParameter("estado", SolicitudIdempotente.COMPLETADA)
                .setParameter("limite", limite)
                .executeUpdate();
    }

    public PagoDetalleResponse obtenerPago(UUID id) {
        Pago pago = pagos.obtener(id).orElseThrow(ExcepcionApi::noEncontrado);
        Recibo recibo = pagos.obtenerReciboDePago(id).orElse(null);
        List<AplicacionPago> aplicaciones = pagos.listarAplicaciones(id);
        BigDecimal aplicado = aplicaciones.stream()
                .map(AplicacionPago::getMonto)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credito = "Anulado".equals(pago.getEstado())
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN)
                : nz(pago.getMontoContrato()).subtract(aplicado).setScale(2, RoundingMode.HALF_EVEN);
        return aDetalle(pago, recibo, aplicaciones, credito);
    }

    public ReciboResponse obtenerRecibo(long numero) {
        if (numero <= 0) {
            throw ExcepcionApi.solicitudInvalida(
                    "El número de recibo debe ser un entero positivo.");
        }
        Recibo recibo = pagos.obtenerRecibo(numero).orElseThrow(ExcepcionApi::noEncontrado);
        ReciboDTO dto = recibo.presentar();
        return new ReciboResponse(
                dto.getNumero(),
                dto.getPagoId().toString(),
                dto.getContratoId().toString(),
                dto.getFechaPago().toString(),
                dto.getContratoInfo(),
                decimal(dto.getMontoOriginal()),
                dto.getMonedaOriginal(),
                decimal(dto.getMontoContrato()),
                dto.getMonedaContrato(),
                dto.getMetodo(),
                dto.getReferencia(),
                dto.isAnulado());
    }

    public PagoDetalleResponse anular(UUID id, String motivo) {
        String limpio = textoRequerido(motivo, "motivo de anulación", 500);
        Pago pago = pagos.anular(id, limpio).orElseThrow(ExcepcionApi::noEncontrado);
        return obtenerPago(pago.getId());
    }

    public EstadoCuentaResponse estadoCuenta(UUID contratoId, LocalDate corte) {
        Objects.requireNonNull(contratoId, "Falta el contrato.");
        LocalDate fechaSolicitada = corte;
        EstadoCuentaResponse respuesta = tx.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.OPERAR_ALQUILERES);
            LocalDate fechaCorte = fechaSolicitada == null
                    ? new RelojService().leer(session).fecha() : fechaSolicitada;
            Contrato contrato = session.createQuery("""
                            from Contrato c
                            join fetch c.unidad
                            join fetch c.inquilino
                            left join fetch c.garantiaSeguimiento
                            where c.id = :id
                            """, Contrato.class)
                    .setParameter("id", contratoId)
                    .uniqueResult();
            if (contrato == null) return null;

            List<Cargo> cargos = session.createQuery("""
                            from Cargo c
                            where c.contratoId = :contratoId and c.fechaEmision <= :corte
                            order by c.fechaEmision, c.periodo, c.tipo
                            """, Cargo.class)
                    .setParameter("contratoId", contratoId)
                    .setParameter("corte", fechaCorte)
                    .getResultList();
            List<Pago> listaPagos = session.createQuery("""
                            from Pago p
                            where p.contratoId = :contratoId and p.fechaPago <= :corte
                            order by p.fechaPago, p.id
                            """, Pago.class)
                    .setParameter("contratoId", contratoId)
                    .setParameter("corte", fechaCorte)
                    .getResultList();

            Map<UUID, Pago> pagosPorId = new HashMap<>();
            for (Pago pago : listaPagos) pagosPorId.put(pago.getId(), pago);

            Instant finCorte = fechaCorte.plusDays(1)
                    .atStartOfDay(RelojService.ZONA_OPERATIVA).toInstant();

            Set<UUID> cargosVigentes = new HashSet<>();
            for (Cargo cargo : cargos) {
                boolean anuladoAlCorte = ("Cancelado".equals(cargo.getEstadoPersistido())
                        || "Anulado".equals(cargo.getEstadoPersistido()))
                        && (cargo.getAnuladoEn() == null || cargo.getAnuladoEn().isBefore(finCorte));
                if (!anuladoAlCorte) {
                    cargosVigentes.add(cargo.getId());
                }
            }

            Map<UUID, BigDecimal> aplicadoPorCargo = new HashMap<>();
            Map<UUID, BigDecimal> aplicadoIncluidoPorPago = new HashMap<>();
            if (!listaPagos.isEmpty()) {
                List<AplicacionPago> aplicaciones = session.createQuery("""
                                from AplicacionPago a where a.pagoId in :pagos
                                """, AplicacionPago.class)
                        .setParameter("pagos", pagosPorId.keySet())
                        .getResultList();
                for (AplicacionPago aplicacion : aplicaciones) {
                    Pago pago = pagosPorId.get(aplicacion.getPagoId());
                    if (pago == null) continue;
                    boolean pagoAnuladoAlCorte = "Anulado".equals(pago.getEstado())
                            && (pago.getAnuladoEn() == null || pago.getAnuladoEn().isBefore(finCorte));
                    if (pagoAnuladoAlCorte) continue;
                    if (aplicacion.getRevertidaEn() != null
                            && aplicacion.getRevertidaEn().isBefore(finCorte)) continue;
                    if (aplicacion.getFechaAplicacion() != null
                            && aplicacion.getFechaAplicacion().isAfter(fechaCorte)) continue;
                    aplicadoPorCargo.merge(aplicacion.getCargoId(),
                            aplicacion.getMonto(), BigDecimal::add);
                    if (cargosVigentes.contains(aplicacion.getCargoId())) {
                        aplicadoIncluidoPorPago.merge(aplicacion.getPagoId(),
                                aplicacion.getMonto(), BigDecimal::add);
                    }
                }
            }
            if (!cargos.isEmpty()) {
                List<UUID> cargoIds = cargos.stream().map(Cargo::getId).toList();
                for (AplicacionPago aplicacion : session.createQuery("""
                                select a from AplicacionPago a, MovimientoGarantia m
                                where a.movimientoId = m.id
                                  and a.cargoId in :cargos
                                  and a.revertidaEn is null
                                  and m.fechaMovimiento <= :corte
                                """, AplicacionPago.class)
                        .setParameter("cargos", cargoIds)
                        .setParameter("corte", fechaCorte)
                        .getResultList()) {
                    aplicadoPorCargo.merge(aplicacion.getCargoId(),
                            aplicacion.getMonto(), BigDecimal::add);
                }
            }

            Map<UUID, Long> recibos = new HashMap<>();
            if (!listaPagos.isEmpty()) {
                for (Object[] fila : session.createQuery("""
                                select r.numero, p.id from Recibo r join r.pago p
                                where p.id in :pagos
                                """, Object[].class)
                        .setParameter("pagos", pagosPorId.keySet())
                        .getResultList()) {
                    recibos.put((UUID) fila[1], ((Number) fila[0]).longValue());
                }
            }

            List<EstadoCuentaResponse.CargoEstadoCuenta> cargosDto = new ArrayList<>();
            BigDecimal totalCargos = BigDecimal.ZERO;
            BigDecimal totalPagado = BigDecimal.ZERO;
            for (Cargo cargo : cargos) {
                BigDecimal importe = nz(cargo.getImporte());
                BigDecimal aplicado = nz(aplicadoPorCargo.get(cargo.getId()));
                cargo.establecerEstadoDerivado(aplicado, fechaCorte);
                String estado = cargo.getEstado();
                BigDecimal saldo = cargo.saldoPendiente(aplicado);
                if (!"Anulado".equals(estado)) {
                    totalCargos = totalCargos.add(importe);
                    totalPagado = totalPagado.add(aplicado);
                }
                cargosDto.add(new EstadoCuentaResponse.CargoEstadoCuenta(
                        cargo.getId().toString(),
                        cargo.getTipo(),
                        cargo.getPeriodo().toString(),
                        cargo.getFechaEmision().toString(),
                        cargo.getVenceEl().toString(),
                        cargo.getConcepto(),
                        decimal(importe),
                        decimal(aplicado),
                        decimal(saldo),
                        estado));
            }

            List<EstadoCuentaResponse.PagoEstadoCuenta> pagosDto = new ArrayList<>();
            BigDecimal totalCredito = BigDecimal.ZERO;
            for (Pago pago : listaPagos) {
                boolean anulado = "Anulado".equals(pago.getEstado());
                BigDecimal aplicado = anulado ? BigDecimal.ZERO
                        : nz(aplicadoIncluidoPorPago.get(pago.getId()));
                BigDecimal credito = anulado ? BigDecimal.ZERO
                        : nz(pago.getMontoContrato()).subtract(aplicado);
                if (!anulado) totalCredito = totalCredito.add(credito);
                pagosDto.add(new EstadoCuentaResponse.PagoEstadoCuenta(
                        pago.getId().toString(),
                        recibos.get(pago.getId()),
                        pago.getFechaPago().toString(),
                        decimal(pago.getMontoOriginal()),
                        pago.getMonedaOriginal(),
                        decimal(pago.getMontoContrato()),
                        pago.getMetodo(),
                        pago.getReferencia(),
                        pago.getEstado(),
                        decimal(aplicado),
                        decimal(credito)));
            }

            Garantia garantia = contrato.getGarantiaSeguimiento();
            EstadoCuentaResponse.GarantiaEstadoCuenta garantiaDto = garantia == null ? null
                    : new EstadoCuentaResponse.GarantiaEstadoCuenta(
                    decimal(contrato.getDepositoPactado()),
                    decimal(garantia.getSaldoActual()));

            return new EstadoCuentaResponse(
                    contrato.getId().toString(),
                    fechaCorte.toString(),
                    contrato.getMoneda(),
                    decimal(contrato.getCanon()),
                    cargosDto,
                    pagosDto,
                    new EstadoCuentaResponse.TotalesEstadoCuenta(
                            decimal(totalCargos),
                            decimal(totalPagado),
                            decimal(totalCargos.subtract(totalPagado)),
                            decimal(totalCredito)),
                    garantiaDto);
        });
        if (respuesta == null) throw ExcepcionApi.noEncontrado();
        return respuesta;
    }

    public CarteraResponse consultarCartera(LocalDate corte, UUID contratoId,
                                            YearMonth periodo, String moneda, String texto) {
        CarteraResumenDTO resumen = cobranza.consultarCartera(corte, contratoId, periodo, moneda, texto);
        List<CarteraResponse.Item> items = resumen.items().stream()
                .map(item -> new CarteraResponse.Item(
                        item.cargoId().toString(),
                        item.contratoId().toString(),
                        item.contratoInfo(),
                        item.moneda(),
                        item.tipo(),
                        item.periodo().toString(),
                        item.fechaEmision().toString(),
                        item.venceEl().toString(),
                        item.concepto(),
                        decimal(item.importe()),
                        decimal(item.aplicado()),
                        decimal(item.saldo()),
                        item.estado(),
                        item.diasVencidos(),
                        item.tramo()))
                .toList();
        List<CarteraResponse.TotalMoneda> totales = resumen.totalesPorMoneda().stream()
                .map(t -> new CarteraResponse.TotalMoneda(
                        t.moneda(),
                        t.cantidadCargos(),
                        decimal(t.alDia()),
                        decimal(t.tramo1a30()),
                        decimal(t.tramo31a60()),
                        decimal(t.tramo61a90()),
                        decimal(t.tramoMasDe90()),
                        decimal(t.totalSaldo())))
                .toList();
        return new CarteraResponse(resumen.corte().toString(), items, totales);
    }

    public PrevisualizacionLoteResponse previsualizarGeneracionMes(YearMonth periodo) {
        PrevisualizacionLoteDTO previa = cobranza.previsualizarGeneracionMes(periodo);
        List<PrevisualizacionLoteResponse.Item> items = previa.items().stream()
                .map(i -> new PrevisualizacionLoteResponse.Item(
                        i.contratoId().toString(),
                        i.contratoInfo(),
                        i.moneda(),
                        decimal(i.canon()),
                        i.periodo().toString(),
                        i.venceEl().toString(),
                        i.yaExistente(),
                        decimal(i.creditoDisponible()),
                        decimal(i.creditoAplicable()),
                        decimal(i.saldoResultante())))
                .toList();
        return new PrevisualizacionLoteResponse(
                previa.periodo(), previa.totalElegibles(), previa.porGenerar(), previa.omitidos(), items);
    }

    public ResultadoLoteResponse generarMes(YearMonth periodo) {
        try (var ejecucion = ni.edu.uam.proyectofinalprogramacionappescritorio.util.RegistroTareaUnica.H1
                .iniciar("Generación mensual de rentas (H1)")) {
            ResultadoLoteDTO resultado = cobranza.generarMes(periodo, ejecucion::estaCancelada, null, null);
            return new ResultadoLoteResponse(
                    resultado.periodo(),
                    resultado.totalElegibles(),
                    resultado.confirmados(),
                    resultado.omitidos(),
                    resultado.fallidos(),
                    resultado.pendientes(),
                    resultado.cancelado(),
                    resultado.mensaje(),
                    resultado.cargosGenerados().stream().map(UUID::toString).toList());
        } catch (IllegalStateException conflicto) {
            throw new ConflictoDatosException(conflicto.getMessage());
        }
    }

    public ResultadoRevisionH2Response revisarMora(LocalDate fecha) {
        try (var ejecucion = ni.edu.uam.proyectofinalprogramacionappescritorio.util.RegistroTareaUnica.H2
                .iniciar("Revisión de vencimientos y mora (H2)")) {
            ResultadoRevisionH2DTO resultado = cobranza.revisarMoraYVencimientos(fecha, ejecucion::estaCancelada);
            return new ResultadoRevisionH2Response(
                    resultado.fechaEvaluacion().toString(),
                    resultado.contratosEvaluados(),
                    resultado.marcadosPorVencer(),
                    resultado.marcadosVencido(),
                    resultado.morasGeneradas(),
                    resultado.incidentes(),
                    resultado.cargosMoraGenerados().stream().map(UUID::toString).toList());
        } catch (IllegalStateException conflicto) {
            throw new ConflictoDatosException(conflicto.getMessage());
        }
    }

    public Map<String, String> anularCargo(UUID cargoId, String motivo) {
        String limpio = textoRequerido(motivo, "motivo de anulación", 500);
        try {
            cargos.anular(cargoId, limpio);
        } catch (SQLException e) {
            throw new IllegalStateException("No se pudo anular el cargo.", e);
        }
        return Map.of("cargoId", cargoId.toString(), "estado", "Anulado");
    }

    public AplicacionResponse revertirAplicacionCredito(UUID aplicacionId, String motivo) {
        String limpio = textoRequerido(motivo, "motivo de reversión", 500);
        AplicacionPago revertida = pagos.revertirAplicacionCredito(aplicacionId, limpio);
        return new AplicacionResponse(revertida.getCargoId().toString(), decimal(revertida.getMonto()));
    }

    private PagoRegistroResponse registrarEnSesion(Session session, String clave,
                                                   String huella, DatosPago datos) {
        SesionUsuario sesion = SesionUsuario.getActual();
        if (sesion == null) throw new SecurityException("No hay una sesión activa.");

        SolicitudIdempotente existente = buscarPorClave(session, clave);
        if (existente != null) {
            return repetir(existente, huella, sesion);
        }

        RelojService.TiempoOperativo tiempo = pagos.comprobarReloj(session);

        SolicitudIdempotente registro = new SolicitudIdempotente(clave,
                sesion.getUsuarioId(), RECURSO, huella, tiempo.instante());
        session.persist(registro);
        session.flush();

        Pago pago = new Pago();
        pago.setContratoId(datos.contratoId());
        pago.setFechaPago(datos.fechaPago());
        pago.setMonedaOriginal(datos.moneda());
        pago.setMontoOriginal(datos.monto());
        pago.setMetodo(datos.metodo());
        pago.setReferencia(datos.referencia());
        pago.setNotas(datos.notas());
        pago.setEstado("Registrado");

        List<AplicacionPago> aplicaciones = datos.distribucion().stream()
                .map(d -> new AplicacionPago(null, d.cargoId(), d.monto()))
                .toList();
        PagoService.RegistroPago resultado = pagos.registrarPagoEnSesion(
                session, pago, aplicaciones, tiempo, datos.aplicacionAutomatica());

        PagoRegistroResponse respuesta = new PagoRegistroResponse(
                resultado.pago().getId().toString(),
                resultado.recibo().getNumero(),
                decimal(resultado.pago().getMontoContrato()),
                decimal(resultado.credito()));
        registro.completar(201, Json.escribir(respuesta), tiempo.instante());
        return respuesta;
    }

    private PagoRegistroResponse buscarRepeticion(String clave, String huella) {
        return tx.ejecutar(session -> {
            SesionUsuario sesion = SesionUsuario.getActual();
            if (sesion == null) return null;
            SolicitudIdempotente existente = buscarPorClave(session, clave);
            return existente == null ? null : repetir(existente, huella, sesion);
        });
    }

    private static PagoRegistroResponse repetir(SolicitudIdempotente existente, String huella,
                                                SesionUsuario sesion) {
        if (!existente.getUsuarioId().equals(sesion.getUsuarioId())
                || !RECURSO.equals(existente.getRecurso())
                || !existente.getHashPeticion().equals(huella)) {
            throw new ConflictoDatosException(
                    "La Idempotency-Key ya fue utilizada con un contenido diferente.");
        }
        if (!existente.isCompletada()) {
            throw new ConflictoDatosException(
                    "La solicitud con esa Idempotency-Key todavía se está procesando.");
        }
        return Json.gson().fromJson(existente.getRespuestaJson(),
                PagoRegistroResponse.class);
    }

    private static SolicitudIdempotente buscarPorClave(Session session, String clave) {
        return session.createQuery(
                        "from SolicitudIdempotente s where s.clave = :clave",
                        SolicitudIdempotente.class)
                .setParameter("clave", clave)
                .uniqueResult();
    }

    private static PagoDetalleResponse aDetalle(Pago pago, Recibo recibo,
                                                List<AplicacionPago> aplicaciones,
                                                BigDecimal credito) {
        List<AplicacionResponse> aplicacionesDto = aplicaciones.stream()
                .map(a -> new AplicacionResponse(a.getCargoId().toString(),
                        decimal(a.getMonto())))
                .toList();
        return new PagoDetalleResponse(
                pago.getId().toString(),
                pago.getContratoId().toString(),
                recibo == null ? pago.getContratoInfo() : recibo.getContratoInfo(),
                pago.getFechaPago().toString(),
                pago.getMonedaOriginal(),
                decimal(pago.getMontoOriginal()),
                decimal(pago.getMontoContrato()),
                pago.getMonedaContrato(),
                pago.getMetodo(),
                pago.getReferencia(),
                pago.getNotas(),
                pago.getEstado(),
                recibo == null ? null : recibo.getNumero(),
                decimal(credito),
                aplicacionesDto,
                pago.getMotivoAnulacion(),
                RelojService.presentar(pago.getAnuladoEn()),
                pago.getAnuladoPor());
    }

    private static DatosPago validar(PagoRequest solicitud) {
        if (solicitud == null) {
            throw ExcepcionApi.entidadNoProcesable("El cuerpo del pago es obligatorio.");
        }
        UUID contratoId = uuid(solicitud.contratoId(), "contratoId");
        LocalDate fechaPago = fecha(solicitud.fechaPago(), "fechaPago");
        String moneda = textoRequerido(solicitud.moneda(), "moneda", 3)
                .toUpperCase(Locale.ROOT);
        if (!MONEDAS.contains(moneda)) {
            throw ExcepcionApi.entidadNoProcesable("La moneda debe ser USD o NIO.");
        }
        BigDecimal monto = monto(solicitud.monto(), "monto");
        String metodo = textoRequerido(solicitud.metodo(), "metodo", 24);
        String referencia = textoOpcional(solicitud.referencia(), "referencia", 100);
        String notas = textoOpcional(solicitud.notas(), "notas", 255);

        List<Distribucion> distribucion = new ArrayList<>();
        if (solicitud.distribucion() != null) {
            if (solicitud.distribucion().size() > MAXIMO_DISTRIBUCIONES) {
                throw ExcepcionApi.entidadNoProcesable(
                        "La distribución no puede superar " + MAXIMO_DISTRIBUCIONES + " cargos.");
            }
            Set<UUID> vistos = new HashSet<>();
            for (var fila : solicitud.distribucion()) {
                if (fila == null) {
                    throw ExcepcionApi.entidadNoProcesable(
                            "La distribución contiene una fila vacía.");
                }
                UUID cargoId = uuid(fila.cargoId(), "cargoId");
                if (!vistos.add(cargoId)) {
                    throw ExcepcionApi.entidadNoProcesable(
                            "La distribución repite el mismo cargo.");
                }
                distribucion.add(new Distribucion(cargoId,
                        monto(fila.monto(), "monto de distribución")));
            }
        }
        boolean aplicacionAutomatica = Boolean.TRUE.equals(solicitud.aplicacionAutomatica());
        if (aplicacionAutomatica && !distribucion.isEmpty()) {
            throw ExcepcionApi.entidadNoProcesable(
                    "La aplicación automática no puede combinarse con distribución manual.");
        }
        return new DatosPago(contratoId, fechaPago, moneda, monto, metodo,
                referencia, notas, List.copyOf(distribucion), aplicacionAutomatica);
    }

    private static String claveUuid(String valor) {
        String limpio = textoRequerido(valor, "Idempotency-Key", 36);
        try {
            return UUID.fromString(limpio).toString();
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "La cabecera Idempotency-Key debe ser un UUID válido.");
        }
    }

    private static String huella(DatosPago datos) {
        String distribucion = datos.distribucion().stream()
                .map(d -> d.cargoId() + ":" + d.monto().toPlainString())
                .sorted(Comparator.naturalOrder())
                .reduce((a, b) -> a + "," + b)
                .orElse("");
        String canonica = datos.contratoId() + "|" + datos.fechaPago() + "|"
                + datos.moneda() + "|" + datos.monto().toPlainString() + "|"
                + datos.metodo() + "|" + nulo(datos.referencia()) + "|"
                + nulo(datos.notas()) + "|" + distribucion
                + (datos.aplicacionAutomatica() ? "|AUTO" : "");
        try {
            byte[] resumen = MessageDigest.getInstance("SHA-256")
                    .digest(canonica.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(resumen);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("No se pudo calcular la huella de la petición.", e);
        }
    }

    private static String nulo(String valor) {
        return valor == null ? "" : valor;
    }

    private static UUID uuid(String valor, String campo) {
        String limpio = textoRequerido(valor, campo, 36);
        try {
            return UUID.fromString(limpio);
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "El campo " + campo + " no es un identificador válido.");
        }
    }

    private static LocalDate fecha(String valor, String campo) {
        String limpio = textoRequerido(valor, campo, 10);
        try {
            return LocalDate.parse(limpio);
        } catch (DateTimeParseException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "El campo " + campo + " debe tener el formato AAAA-MM-DD.");
        }
    }

    private static BigDecimal monto(String valor, String campo) {
        String limpio = textoRequerido(valor, campo, 40);
        BigDecimal numero;
        try {
            numero = ParserMonto.parsear(limpio, campo);
        } catch (NumberFormatException e) {
            throw ExcepcionApi.solicitudInvalida(
                    "El campo " + campo + " debe ser un número decimal.");
        } catch (IllegalArgumentException e) {
            throw ExcepcionApi.entidadNoProcesable(e.getMessage());
        }
        if (numero.signum() <= 0) {
            throw ExcepcionApi.entidadNoProcesable(
                    "El campo " + campo + " debe ser mayor que cero.");
        }
        return numero;
    }

    private static String textoRequerido(String valor, String campo, int maximo) {
        String limpio = textoOpcional(valor, campo, maximo);
        if (limpio == null) {
            throw ExcepcionApi.entidadNoProcesable(
                    "El campo " + campo + " es obligatorio.");
        }
        return limpio;
    }

    private static String textoOpcional(String valor, String campo, int maximo) {
        if (valor == null) return null;
        String limpio = valor.strip();
        if (limpio.isEmpty()) return null;
        if (limpio.length() > maximo) {
            throw ExcepcionApi.entidadNoProcesable(
                    "El campo " + campo + " no puede superar " + maximo + " caracteres.");
        }
        return limpio;
    }

    private static BigDecimal nz(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor;
    }

    private static String decimal(BigDecimal valor) {
        return nz(valor).setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }

    private record DatosPago(UUID contratoId, LocalDate fechaPago, String moneda,
                             BigDecimal monto, String metodo, String referencia,
                             String notas, List<Distribucion> distribucion,
                             boolean aplicacionAutomatica) { }

    private record Distribucion(UUID cargoId, BigDecimal monto) { }
}
