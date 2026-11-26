package ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto;

import ni.edu.uam.proyectofinalprogramacionappescritorio.ComposicionAplicacion;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.ActualizacionMoraH2;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.ActualizacionTasaH3;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.DatabaseConfig;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateUtil;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AlmacenAdjuntos;
import org.hibernate.SessionFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.servlet.support.SpringBootServletInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.context.support.GenericApplicationContext;

import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Punto de entrada estándar Servlet 6.1 para desplegar {@code ROOT.war} en Apache Tomcat 11.
 * Arranca en 127.0.0.1 según el conector del contenedor e inicializa las tareas H2 y H3 una sola vez
 * sin requerir JavaFX ni Tomcat embebido.
 */
@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import(ConfiguracionNucleoApi.class)
public class LatchApiServletInitializer extends SpringBootServletInitializer {

    private final AtomicBoolean tareasIniciadas = new AtomicBoolean(false);

    @Override
    protected SpringApplicationBuilder configure(SpringApplicationBuilder builder) {
        Map<String, String> entorno = System.getenv();
        Path envPath = DatabaseConfig.archivoEntorno();
        String llaveFx = "false".equalsIgnoreCase(entorno.get("LATCH_FX_CONSULTOR"))
                ? null : entorno.get("LATCH_FX_API_KEY");
        String adjuntosTest = System.getProperty("latch.war.adjuntos.dir");

        return builder
                .sources(LatchApiServletInitializer.class)
                .registerShutdownHook(false)
                .properties(Map.of(
                        "spring.web.resources.add-mappings", "false",
                        "spring.mvc.problemdetails.enabled", "false",
                        "spring.main.banner-mode", "off",
                        "latch.servidor.embebido", "false"))
                .initializers(ctx -> {
                    if (ctx instanceof GenericApplicationContext contexto) {
                        contexto.registerBean(SessionFactory.class,
                                () -> construirSessionFactory(envPath, entorno),
                                def -> def.setDestroyMethodName("close"));
                        if (adjuntosTest != null && !adjuntosTest.isBlank()) {
                            Path dir = Path.of(adjuntosTest.strip());
                            contexto.registerBean(AlmacenAdjuntos.class, () -> new AlmacenAdjuntos(dir));
                        }
                        contexto.registerBean(ActualizacionTasaH3.class,
                                () -> ActualizacionTasaH3.crear(
                                        contexto.getBean(ComposicionAplicacion.class).transacciones(), llaveFx),
                                def -> def.setDestroyMethodName("close"));
                        contexto.registerBean(ActualizacionMoraH2.class,
                                () -> new ActualizacionMoraH2(
                                        contexto.getBean(ComposicionAplicacion.class).cobranza()),
                                def -> def.setDestroyMethodName("close"));
                    }
                })
                .listeners((ApplicationListener<ApplicationReadyEvent>) event -> iniciarTareasFondo(
                        event.getApplicationContext()));
    }

    private void iniciarTareasFondo(ConfigurableApplicationContext contexto) {
        if (!tareasIniciadas.compareAndSet(false, true)) {
            return;
        }
        contexto.getBean(ActualizacionTasaH3.class).iniciar();
        contexto.getBean(ActualizacionMoraH2.class).iniciar();
    }

    private static SessionFactory construirSessionFactory(Path envPath, Map<String, String> entorno) {
        String jdbcPrueba = System.getProperty("latch.war.test.jdbc.url");
        String driverPrueba = System.getProperty("latch.war.test.jdbc.driver");
        if (jdbcPrueba != null && !jdbcPrueba.isBlank() && "org.h2.Driver".equals(driverPrueba)) {
            Properties props = new Properties();
            props.setProperty("hibernate.connection.driver_class", driverPrueba);
            props.setProperty("hibernate.connection.url", jdbcPrueba.strip());
            props.setProperty("hibernate.connection.username",
                    System.getProperty("latch.war.test.jdbc.user", "sa"));
            props.setProperty("hibernate.connection.password",
                    System.getProperty("latch.war.test.jdbc.password", ""));
            props.setProperty("hibernate.hbm2ddl.auto",
                    System.getProperty("latch.war.test.schema.mode", "validate"));
            props.setProperty("hibernate.jdbc.time_zone", "UTC");
            props.setProperty("hibernate.show_sql", "false");
            return HibernateUtil.construir(props);
        }
        return HibernateUtil.construir(DatabaseConfig.desdeArchivo(envPath, entorno));
    }
}
