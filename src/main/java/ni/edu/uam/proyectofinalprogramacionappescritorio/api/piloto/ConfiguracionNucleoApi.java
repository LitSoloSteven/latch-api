package ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto;

import ni.edu.uam.proyectofinalprogramacionappescritorio.ComposicionAplicacion;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.adjuntos.RutasAdjuntos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.admin.RutasAdmin;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.ServicioLogin;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.RutasCatalogos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ControlIntentosLogin;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.TokenService;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.indicadores.RutasIndicadores;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.mantenimiento.RutasMantenimiento;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.RutasPagos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.AlmacenDocumentosReporte;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.RutasReportes;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.ActualizacionTasaH3;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.tasas.RutasTasas;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.validaciones.ServicioValidaciones;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AlmacenAdjuntos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.MotorBaseRespaldo;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Configuración compartida de la API REST (usada tanto por el WAR en Tomcat 11 como por el modo embebido).
 * No referencia clases de Tomcat embebido para permitir su despliegue directo como WAR con {@code provided}.
 */
@Configuration(proxyBeanMethods = false)
@Import({LoginController.class, CatalogosController.class, TasasController.class,
        IndicadoresController.class, CobranzaController.class, MantenimientoController.class,
        AdminApiController.class, AdjuntosApiController.class, ReportesApiController.class,
        RespuestasApi.class})
public class ConfiguracionNucleoApi {

    @Bean
    ComposicionAplicacion composicion(SessionFactory factory,
                                      ObjectProvider<AlmacenAdjuntos> almacen,
                                      ObjectProvider<MotorBaseRespaldo> motor) {
        return new ComposicionAplicacion(factory, almacen.getIfAvailable(), motor.getIfAvailable());
    }

    @Bean
    TokenService tokens() {
        return new TokenService();
    }

    @Bean
    ControlIntentosLogin controlIntentos() {
        return new ControlIntentosLogin();
    }

    @Bean
    ServicioLogin servicioLogin(ComposicionAplicacion composicion, TokenService tokens,
                                ControlIntentosLogin controlIntentos) {
        return new ServicioLogin(composicion.autenticacion(), composicion.usuarios(), tokens, controlIntentos);
    }

    @Bean(destroyMethod = "close")
    AlmacenDocumentosReporte almacenDocumentosReporte() {
        return new AlmacenDocumentosReporte();
    }

    @Bean
    RutasAdmin rutasAdmin(ComposicionAplicacion composicion, TokenService tokens,
                          ControlIntentosLogin controlIntentos) {
        return new RutasAdmin(composicion.transacciones(), composicion.usuarios(),
                composicion.configuracion(), composicion.auditoria(), composicion.respaldos(),
                tokens, controlIntentos);
    }

    @Bean
    RutasAdjuntos rutasAdjuntos(ComposicionAplicacion composicion) {
        return new RutasAdjuntos(composicion.adjuntos());
    }

    @Bean
    RutasReportes rutasReportes(ComposicionAplicacion composicion, AlmacenDocumentosReporte almacen) {
        return new RutasReportes(composicion.transacciones(), composicion.reportes(),
                composicion.dashboard(), composicion.pagosApi(), composicion.tasas(), almacen);
    }

    @Bean
    ServicioValidaciones servicioValidaciones(ComposicionAplicacion composicion) {
        return new ServicioValidaciones(composicion.transacciones());
    }

    @Bean
    RutasCatalogos rutasCatalogos(ComposicionAplicacion composicion) {
        return new RutasCatalogos(composicion.catalogosApi());
    }

    @Bean
    RutasTasas rutasTasas(ComposicionAplicacion composicion, ActualizacionTasaH3 h3) {
        return new RutasTasas(composicion.tasas(), h3);
    }

    @Bean
    RutasIndicadores rutasIndicadores(ComposicionAplicacion composicion) {
        return new RutasIndicadores(composicion.dashboard());
    }

    @Bean
    RutasPagos rutasPagos(ComposicionAplicacion composicion) {
        return new RutasPagos(composicion.pagosApi());
    }

    @Bean
    RutasMantenimiento rutasMantenimiento(ComposicionAplicacion composicion) {
        return new RutasMantenimiento(composicion.mantenimiento());
    }

    @Bean
    FiltroApi filtroApi(
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> rutasMvc,
            ComposicionAplicacion composicion, TokenService tokens) {
        return new FiltroApi(rutasMvc, composicion.autenticacion(), tokens);
    }
}
