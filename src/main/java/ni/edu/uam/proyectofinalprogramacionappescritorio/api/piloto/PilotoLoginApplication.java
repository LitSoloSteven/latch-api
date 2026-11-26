package ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto;

import ni.edu.uam.proyectofinalprogramacionappescritorio.ComposicionAplicacion;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ApiConfig;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.ActualizacionMoraH2;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.ActualizacionTasaH3;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.DatabaseConfig;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateUtil;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AlmacenAdjuntos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.MotorBaseRespaldo;
import org.hibernate.SessionFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.PortInUseException;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.support.GenericApplicationContext;

import java.net.BindException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Supplier;

/** Arranque embebido de la API HTTP Latch (pruebas de integración y ejecutor local {@code IniciarApi}). */
@SpringBootConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import(ConfiguracionNucleoApi.class)
public class PilotoLoginApplication {

    public static ServletWebServerApplicationContext iniciarLocal() {
        Path env = DatabaseConfig.archivoEntorno();
        ApiConfig config = ApiConfig.desdeArchivo(env, System.getenv());
        String llaveFx = "false".equalsIgnoreCase(System.getenv("LATCH_FX_CONSULTOR"))
                ? null : System.getenv("LATCH_FX_API_KEY");
        var contexto = (ServletWebServerApplicationContext) iniciar(config, () -> HibernateUtil.construir(
                DatabaseConfig.desdeArchivo(env, System.getenv())), llaveFx, null, null);
        contexto.getBean(ActualizacionMoraH2.class).iniciar();
        return contexto;
    }

    public static boolean puertoOcupado(Throwable error) {
        for (Throwable causa = error; causa != null; causa = causa.getCause()) {
            if (causa instanceof PortInUseException || causa instanceof BindException) return true;
        }
        return false;
    }

    public static ConfigurableApplicationContext iniciar(ApiConfig config, Supplier<SessionFactory> factory) {
        return iniciar(config, factory, null, null, null);
    }

    public static ConfigurableApplicationContext iniciar(ApiConfig config, Supplier<SessionFactory> factory,
                                                         AlmacenAdjuntos almacen, MotorBaseRespaldo motor) {
        return iniciar(config, factory, null, almacen, motor);
    }

    private static ConfigurableApplicationContext iniciar(
            ApiConfig config, Supplier<SessionFactory> factory, String llaveFx,
            AlmacenAdjuntos almacen, MotorBaseRespaldo motor) {
        SpringApplication app = new SpringApplication(PilotoLoginApplication.class);
        app.setRegisterShutdownHook(false);
        app.setDefaultProperties(Map.of(
                "spring.web.resources.add-mappings", "false",
                "spring.mvc.problemdetails.enabled", "false",
                "spring.main.banner-mode", "off",
                "logging.level.org.apache.coyote.http11.Http11Processor", "WARN",
                "latch.servidor.embebido", "true"));
        app.addInitializers((GenericApplicationContext contexto) -> {
            contexto.registerBean(ApiConfig.class, () -> config);
            contexto.registerBean(SessionFactory.class, factory,
                    definicion -> definicion.setDestroyMethodName("close"));
            if (almacen != null) {
                contexto.registerBean(AlmacenAdjuntos.class, () -> almacen);
            }
            if (motor != null) {
                contexto.registerBean(MotorBaseRespaldo.class, () -> motor);
            }
            contexto.registerBean(ActualizacionTasaH3.class,
                    () -> ActualizacionTasaH3.crear(contexto.getBean(ComposicionAplicacion.class).transacciones(), llaveFx),
                    definicion -> definicion.setDestroyMethodName("close"));
            contexto.registerBean(ActualizacionMoraH2.class,
                    () -> new ActualizacionMoraH2(contexto.getBean(ComposicionAplicacion.class).cobranza()),
                    definicion -> definicion.setDestroyMethodName("close"));
        });
        // El personalizador de Spring Boot debe conservar el límite de ProtocoloApi.
        var contexto = app.run("--server.http2.enabled=false", "--server.forward-headers-strategy=none",
                "--server.tomcat.max-keep-alive-requests=1");
        contexto.getBean(ActualizacionTasaH3.class).iniciar();
        return contexto;
    }

    @Bean
    @ConditionalOnProperty(name = "latch.servidor.embebido", havingValue = "true")
    TomcatServletWebServerFactory servidor(ApiConfig config) throws UnknownHostException {
        InetAddress loopback = InetAddress.getByName(ApiConfig.HOST_LOCAL);
        TomcatServletWebServerFactory servidor = new TomcatServletWebServerFactory(config.puerto());
        servidor.setProtocol(ProtocoloApi.class.getName());
        servidor.addConnectorCustomizers(conector -> {
            var protocolo = (ProtocoloApi) conector.getProtocolHandler();
            conector.setPort(config.puerto());
            protocolo.setAddress(loopback);
            protocolo.configurar(conector);
        });
        return servidor;
    }
}
