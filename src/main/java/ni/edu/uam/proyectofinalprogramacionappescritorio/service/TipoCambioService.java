package ni.edu.uam.proyectofinalprogramacionappescritorio.service;

import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.TipoCambio;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Usuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.contrato.util.ParserMonto;
import org.hibernate.Session;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Registro y autorización de tasas NIO por USD. Las tasas son inmutables:
 * autorizar una tasa informativa crea una nueva instantánea autorizada.
 */
public final class TipoCambioService {
    public static final int LIMITE_MAXIMO = 200;
    public static final String MENSAJE_TASA_DUPLICADA =
            "Ya existe una tasa autorizada para esa fecha.";
    public static final String MENSAJE_PROPUESTA_EXISTENTE =
            "Ya hay una propuesta para esa fecha. Selecciónala para editarla.";
    public static final String MENSAJE_PROPUESTA_ANTERIOR =
            "Esta propuesta fue corregida. Selecciona la versión vigente.";
    public static final String MENSAJE_FUERA_DE_BANDA =
            "La tasa está fuera de la banda 1–100 NIO/USD; el Propietario debe confirmar la revisión.";

    private static final long PREFIJO_BLOQUEO_TASA = 0x4C41544300000000L;
    private static final Object ESCRITURAS_TASAS = new Object();

    private final HibernateTransactions transactions;
    private final PermisoService permisos = new PermisoService();
    private final AuditoriaService auditoria = new AuditoriaService();
    private final RelojService reloj = new RelojService();

    public TipoCambioService(HibernateTransactions transactions) {
        this.transactions = Objects.requireNonNull(transactions);
    }

    public List<TipoCambio> listar(LocalDate fecha, Boolean autorizada, int limite) {
        return listar(fecha, autorizada, limite, false);
    }

    public List<TipoCambio> listar(LocalDate fecha, Boolean autorizada, int limite, boolean operativa) {
        if (limite < 1 || limite > LIMITE_MAXIMO) {
            throw new IllegalArgumentException(
                    "El límite debe estar entre 1 y " + LIMITE_MAXIMO + ".");
        }
        return transactions.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
            StringBuilder hql = new StringBuilder(
                    "select t from TipoCambio t left join fetch t.autorizadoPor where 1 = 1");
            if (fecha != null) hql.append(" and t.fecha = :fecha");
            if (autorizada != null) {
                hql.append(autorizada
                        ? " and t.autorizadoPor is not null"
                        : " and t.autorizadoPor is null");
            }
            if (operativa) {
                hql.append("""
                         and (t.autorizadoPor is not null or not exists (
                             select 1 from TipoCambio otra where otra.fecha = t.fecha and (
                                 otra.autorizadoPor is not null or otra.registradoEn > t.registradoEn or
                                 (otra.registradoEn = t.registradoEn and otra.id > t.id)
                             )
                         ))
                        """);
            }
            hql.append(" order by t.fecha desc, t.registradoEn desc, t.id desc");
            var consulta = session.createQuery(hql.toString(), TipoCambio.class)
                    .setMaxResults(limite);
            if (fecha != null) consulta.setParameter("fecha", fecha);
            return consulta.getResultList();
        });
    }

    public Optional<TipoCambio> obtener(UUID id) {
        Objects.requireNonNull(id, "Falta el identificador de la tasa.");
        return transactions.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
            return Optional.ofNullable(session.find(TipoCambio.class, id));
        });
    }

    public Optional<TipoCambio> vigente(LocalDate fecha) {
        Objects.requireNonNull(fecha, "Falta la fecha de la tasa.");
        return transactions.ejecutar(session -> {
            permisos.exigir(session, SesionUsuario.getActual(), Permiso.CONSULTAR_REPORTES);
            return session.createQuery("""
                            select t from TipoCambio t
                            left join fetch t.autorizadoPor
                            where t.fecha = :fecha and t.autorizadoPor is not null
                            order by t.registradoEn desc
                            """, TipoCambio.class)
                    .setParameter("fecha", fecha)
                    .setMaxResults(1)
                    .uniqueResultOptional();
        });
    }

    public LocalDate fechaOperativa() {
        return transactions.ejecutar(session -> reloj.leer(session).fecha());
    }

    public TipoCambio registrar(LocalDate fecha, BigDecimal tasa, String fuente) {
        if (fecha == null) throw new IllegalArgumentException("La fecha de la tasa es obligatoria.");
        validarPropuesta(tasa, fuente);
        return escribir(session -> {
            Usuario actor = permisos.exigir(session, SesionUsuario.getActual(), Permiso.OPERAR_ALQUILERES);
            bloquearFecha(session, fecha);
            var tiempo = reloj.comprobar(session);
            if (fecha.isAfter(tiempo.fecha())) {
                throw new IllegalArgumentException("La fecha de la tasa no puede ser futura.");
            }
            exigirFechaAbierta(session, fecha);
            if (propuestaVigente(session, fecha).isPresent()) {
                throw new ConflictoDatosException(MENSAJE_PROPUESTA_EXISTENTE);
            }
            TipoCambio registro = TipoCambio.informativa(fecha, tasa, fuente, tiempo.instante());
            session.persist(registro);
            auditoria.registrar(session, actor, UUID.randomUUID(), "TASA_REGISTRADA", "tasa:" + registro.getId());
            return registro;
        });
    }

    public Optional<TipoCambio> editar(UUID id, LocalDate fecha, BigDecimal tasa, String fuente) {
        Objects.requireNonNull(id, "Falta el identificador de la tasa.");
        validarPropuesta(tasa, fuente);
        return escribir(session -> {
            Usuario actor = permisos.exigir(session, SesionUsuario.getActual(), Permiso.OPERAR_ALQUILERES);
            TipoCambio origen = session.find(TipoCambio.class, id);
            if (origen == null) return Optional.empty();
            if (!origen.getFecha().equals(fecha)) {
                throw new IllegalArgumentException("La fecha de la propuesta no puede cambiar.");
            }
            bloquearFecha(session, fecha);
            var tiempo = reloj.comprobar(session);
            exigirFechaAbierta(session, fecha);
            exigirPropuestaVigente(session, origen);
            // PostgreSQL marca el inicio de la transacción y almacena el instante con precisión de microsegundos.
            var siguienteInstante = origen.getRegistradoEn().plusNanos(1_000);
            var instante = tiempo.instante().isAfter(siguienteInstante) ? tiempo.instante() : siguienteInstante;
            TipoCambio revision = TipoCambio.informativa(fecha, tasa, fuente, instante);
            session.persist(revision);
            auditoria.registrar(session, actor, UUID.randomUUID(), "TASA_EDITADA",
                    "tasa:" + revision.getId() + " sustituye:" + origen.getId());
            return Optional.of(revision);
        });
    }

    public Optional<TipoCambio> autorizar(UUID id, String motivo) {
        return autorizar(id, motivo, false);
    }

    public Optional<TipoCambio> autorizar(UUID id, String motivo, boolean confirmarFueraDeBanda) {
        Objects.requireNonNull(id, "Falta el identificador de la tasa.");
        if (motivo == null || motivo.isBlank()) {
            throw new IllegalArgumentException("El motivo de autorización es obligatorio.");
        }
        return escribir(session -> {
            Usuario actor = permisos.exigir(session, SesionUsuario.getActual(), Permiso.AUTORIZAR_TASA);
            TipoCambio origen = session.find(TipoCambio.class, id);
            if (origen == null) return Optional.empty();
            bloquearFecha(session, origen.getFecha());
            var tiempo = reloj.comprobar(session);
            exigirFechaAbierta(session, origen.getFecha());
            exigirPropuestaVigente(session, origen);
            if (origen.estaFueraDeBanda() && !confirmarFueraDeBanda) {
                throw new IllegalArgumentException(MENSAJE_FUERA_DE_BANDA);
            }
            TipoCambio autorizada = TipoCambio.autorizada(origen.getFecha(),
                    origen.getNioPorUsd(), origen.getFuente(), tiempo.instante(), actor, motivo);
            session.persist(autorizada);
            auditoria.registrar(session, actor, UUID.randomUUID(), "TASA_AUTORIZADA",
                    "tasa:" + autorizada.getId());
            return Optional.of(autorizada);
        });
    }

    private static void validarPropuesta(BigDecimal tasa, String fuente) {
        if (tasa == null) throw new IllegalArgumentException("Falta la tasa.");
        ParserMonto.validarTasa(tasa, "tasa");
        if (tasa.signum() <= 0) {
            throw new IllegalArgumentException("La tasa debe ser un número positivo.");
        }
        if (fuente == null || fuente.isBlank()) {
            throw new IllegalArgumentException("La fuente de la tasa es obligatoria.");
        }
    }

    private static void exigirFechaAbierta(Session session, LocalDate fecha) {
        if (session.createQuery("""
                select 1 from TipoCambio t where t.fecha = :fecha and t.autorizadoPor is not null
                """, Integer.class).setParameter("fecha", fecha).setMaxResults(1).uniqueResultOptional().isPresent()) {
            throw new ConflictoDatosException(MENSAJE_TASA_DUPLICADA);
        }
    }

    private static Optional<UUID> propuestaVigente(Session session, LocalDate fecha) {
        return session.createQuery("""
                select t.id from TipoCambio t where t.fecha = :fecha and t.autorizadoPor is null
                order by t.registradoEn desc, t.id desc
                """, UUID.class).setParameter("fecha", fecha).setMaxResults(1).uniqueResultOptional();
    }

    private static void exigirPropuestaVigente(Session session, TipoCambio propuesta) {
        if (propuestaVigente(session, propuesta.getFecha()).filter(propuesta.getId()::equals).isEmpty()) {
            throw new ConflictoDatosException(MENSAJE_PROPUESTA_ANTERIOR);
        }
    }

    private <T> T escribir(Function<Session, T> operacion) {
        synchronized (ESCRITURAS_TASAS) {
            return transactions.ejecutar(operacion);
        }
    }

    private static void bloquearFecha(Session session, LocalDate fecha) {
        session.doWork(conexion -> {
            if (!"PostgreSQL".equals(conexion.getMetaData().getDatabaseProductName())) return;
            try (var consulta = conexion.prepareStatement("select pg_advisory_xact_lock(?)")) {
                consulta.setLong(1, PREFIJO_BLOQUEO_TASA + fecha.toEpochDay());
                consulta.execute();
            }
        });
    }
}
