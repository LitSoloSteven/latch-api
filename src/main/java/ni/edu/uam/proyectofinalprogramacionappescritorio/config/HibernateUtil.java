package ni.edu.uam.proyectofinalprogramacionappescritorio.config;

import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.*;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import java.util.Properties;

public final class HibernateUtil {
    private static SessionFactory factory;
    private HibernateUtil() {}

    public static void main(String[] args) {
        try {
            HibernateTransactions tx = new HibernateTransactions(getSessionFactory());
            tx.ejecutar(session -> session.createQuery("select 1", Integer.class).getSingleResult());
            System.out.println("Conexión con PostgreSQL verificada correctamente.");
        } finally {
            shutdown();
        }
    }

    public static synchronized SessionFactory getSessionFactory() {
        if (factory == null || factory.isClosed()) {
            factory = construir(DatabaseConfig.desdeArchivo(DatabaseConfig.archivoEntorno(), System.getenv()));
        }
        return factory;
    }

    public static SessionFactory construir(Properties properties, Class<?>... entidadesAdicionales) {
        Configuration cfg = new Configuration().addProperties(properties)
                .addAnnotatedClass(Usuario.class).addAnnotatedClass(Auditoria.class)
                .addAnnotatedClass(Configuracion.class)
                .addAnnotatedClass(Propiedad.class).addAnnotatedClass(Unidad.class)
                .addAnnotatedClass(Propietario.class).addAnnotatedClass(Garantia.class)
                .addAnnotatedClass(MovimientoGarantia.class)
                .addAnnotatedClass(Inquilino.class).addAnnotatedClass(Contrato.class)
                .addAnnotatedClass(Cargo.class).addAnnotatedClass(Pago.class)
                .addAnnotatedClass(TipoCambio.class).addAnnotatedClass(Recibo.class)
                .addAnnotatedClass(ControlFx.class).addAnnotatedClass(ReferenciaTipoCambio.class)
                .addAnnotatedClass(AplicacionPago.class)
                .addAnnotatedClass(ConsecutivoRecibo.class)
                .addAnnotatedClass(SolicitudIdempotente.class)
                .addAnnotatedClass(ParametroSistema.class)
                .addAnnotatedClass(SolicitudMantenimiento.class)
                .addAnnotatedClass(GastoPropiedad.class)
                .addAnnotatedClass(DocumentoAdjunto.class)
                .addAnnotatedClass(PuertaMantenimiento.class);
        for (Class<?> entidad : entidadesAdicionales) cfg.addAnnotatedClass(entidad);
        try {
            return cfg.buildSessionFactory();
        } catch (RuntimeException e) {
            throw new IllegalStateException("No se pudo iniciar la persistencia. Revisa la conexión y el esquema local.", e);
        }
    }

    public static synchronized void shutdown() {
        if (factory != null) {
            factory.close();
            factory = null;
        }
    }
}
