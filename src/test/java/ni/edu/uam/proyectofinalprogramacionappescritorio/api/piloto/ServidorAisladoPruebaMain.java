package ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto;

import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ApiConfig;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.ActualizacionMoraH2;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateUtil;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Rol;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Usuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AlmacenAdjuntos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.PasswordHasher;
import org.hibernate.SessionFactory;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Proceso servidor independiente (JVM 1) lanzado desde {@code AislamientoDosJvmIT}
 * sobre una base H2 persistente en archivo y escuchando en {@code 127.0.0.1:0}.
 */
public final class ServidorAisladoPruebaMain {
    private ServidorAisladoPruebaMain() { }

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            throw new IllegalArgumentException("Uso: <dbFile> <adjuntosDir> <usuario> <password>");
        }
        String dbFile = Path.of(args[0]).toAbsolutePath().toString().replace("\\", "/");
        Path adjuntosDir = Path.of(args[1]).toAbsolutePath();
        Files.createDirectories(adjuntosDir);
        String usuario = args[2];
        char[] password = args[3].toCharArray();

        Properties props = new Properties();
        props.setProperty("hibernate.connection.driver_class", "org.h2.Driver");
        props.setProperty("hibernate.connection.url", "jdbc:h2:file:" + dbFile + ";MODE=PostgreSQL");
        props.setProperty("hibernate.connection.username", "sa");
        props.setProperty("hibernate.connection.password", "");
        props.setProperty("hibernate.hbm2ddl.auto", "update");
        props.setProperty("hibernate.jdbc.time_zone", "UTC");
        props.setProperty("hibernate.show_sql", "false");

        SessionFactory factory = HibernateUtil.construir(props);
        try {
            HibernateTransactions tx = new HibernateTransactions(factory);
            tx.ejecutar(session -> {
                Long existentes = session.createQuery(
                                "select count(u) from Usuario u where u.nombre = :nombre", Long.class)
                        .setParameter("nombre", usuario)
                        .getSingleResult();
                if (existentes == 0) {
                    session.persist(new Usuario(usuario, new PasswordHasher().crear(password), Rol.PROPIETARIO));
                }
                return null;
            });

            var contexto = (ServletWebServerApplicationContext) PilotoLoginApplication.iniciar(
                    ApiConfig.paraPruebas(0),
                    () -> factory,
                    new AlmacenAdjuntos(adjuntosDir),
                    null);
            try {
                contexto.getBean(ActualizacionMoraH2.class).iniciar();
                System.out.println("LATCH_READY_PORT=" + contexto.getWebServer().getPort());
                System.out.flush();

                try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in))) {
                    String line;
                    while ((line = in.readLine()) != null) {
                        if ("STOP".equalsIgnoreCase(line.strip())) {
                            break;
                        }
                    }
                }
            } finally {
                contexto.close();
            }
        } finally {
            if (!factory.isClosed()) {
                factory.close();
            }
        }
    }
}
