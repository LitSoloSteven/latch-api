package ni.edu.uam.proyectofinalprogramacionappescritorio.api;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.ContratoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.ContratoResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.GarantiaListadoItemResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.HistorialInquilinoResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.InquilinoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.InquilinoResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.PropiedadRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.PropiedadResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.UnidadRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.UnidadResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.dto.ErrorApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CargoDetalleResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CargoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto.ServidorSpringPrueba;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateUtil;
import ni.edu.uam.proyectofinalprogramacionappescritorio.contrato.SaludResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Rol;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Usuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.PasswordHasher;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ApiOperacionF1Test {
    private static final char[] PASSWORD = "ClaveSintetica-2026".toCharArray();
    private static final Gson GSON = new Gson();
    private static final String CORREO_PROPIETARIO = "prop-f1@latch.test";

    private static SessionFactory factory;
    private static ServidorSpringPrueba servidor;
    private static HttpClient cliente;
    private static String base;
    private static String nombrePropietario;
    private static String nombreAsistente;

    @BeforeAll
    static void iniciar() {
        Properties p = new Properties();
        p.setProperty("hibernate.connection.driver_class", "org.h2.Driver");
        p.setProperty("hibernate.connection.url",
                "jdbc:h2:mem:latch_api_op_f1_" + UUID.randomUUID() + ";MODE=PostgreSQL");
        p.setProperty("hibernate.connection.username", "sa");
        p.setProperty("hibernate.connection.password", "");
        p.setProperty("hibernate.hbm2ddl.auto", "create-drop");
        p.setProperty("hibernate.jdbc.time_zone", "UTC");
        p.setProperty("hibernate.show_sql", "false");

        factory = HibernateUtil.construir(p);
        HibernateTransactions tx = new HibernateTransactions(factory);
        String hash = new PasswordHasher().crear(PASSWORD);
        nombrePropietario = "prop-f1-" + UUID.randomUUID().toString().substring(0, 8);
        nombreAsistente = "asis-f1-" + UUID.randomUUID().toString().substring(0, 8);
        tx.ejecutar(session -> {
            session.persist(new Usuario(nombrePropietario, hash, Rol.PROPIETARIO));
            session.persist(new Usuario(nombreAsistente, hash, Rol.ASISTENTE));
            return null;
        });
        SesionUsuario.cerrarSesion();

        servidor = new ServidorSpringPrueba(factory);
        base = servidor.urlBase();
        cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @AfterAll
    static void cerrar() {
        if (cliente != null) cliente.close();
        if (servidor != null) servidor.close();
        if (factory != null && !factory.isClosed()) factory.close();
        SesionUsuario.cerrarSesion();
    }

    @BeforeEach
    void limpiar() {
        new HibernateTransactions(factory).ejecutar(session -> {
            session.createNativeMutationQuery("delete from aplicacion_pago").executeUpdate();
            session.createNativeMutationQuery("delete from movimiento_garantia").executeUpdate();
            session.createNativeMutationQuery("delete from cargo").executeUpdate();
            session.createNativeMutationQuery("delete from garantia").executeUpdate();
            session.createNativeMutationQuery("update contrato set predecesor_id = null").executeUpdate();
            session.createNativeMutationQuery("delete from contrato").executeUpdate();
            session.createNativeMutationQuery("delete from unidad").executeUpdate();
            session.createNativeMutationQuery("delete from inquilino").executeUpdate();
            session.createNativeMutationQuery("delete from propiedad").executeUpdate();
            session.createNativeMutationQuery("delete from propietario").executeUpdate();
            return null;
        });
    }

    @Test
    void saludPublicaEnLoopbackConCabecerasYValidacionDeHost() throws Exception {
        HttpResponse<String> ok = get("/api/v1/salud", null);
        assertEquals(200, ok.statusCode());
        assertEquals("no-store", ok.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals("nosniff", ok.headers().firstValue("X-Content-Type-Options").orElseThrow());
        assertTrue(ok.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
        SaludResponse salud = GSON.fromJson(ok.body(), SaludResponse.class);
        assertEquals("OK", salud.estado());
        assertEquals("America/Managua", salud.zona());

        try (Socket socket = new Socket("127.0.0.1", servidor.puerto())) {
            socket.setSoTimeout(5000);
            String cruda = "GET /api/v1/salud HTTP/1.1\r\nHost: ajeno.example:" + servidor.puerto()
                    + "\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(cruda.getBytes(StandardCharsets.US_ASCII));
            String respuesta = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(respuesta.startsWith("HTTP/1.1 400"), respuesta);
        }
    }

    @Test
    void crudCargosControlaVersionYValidaciones() throws Exception {
        String token = login(nombreAsistente);
        ContratoResponse contrato = crearContratoBase(login(nombrePropietario));

        CargoRequest invalido = new CargoRequest(contrato.id(), "Mora", "2026-11",
                "2026-11-01", "2026-11-05", "50.00", "Mora manual", "Pendiente", null);
        HttpResponse<String> resMora = postJson("/api/v1/cargos", GSON.toJson(invalido), token);
        assertEquals(422, resMora.statusCode());

        CargoRequest crear = new CargoRequest(contrato.id(), "Servicio", "2026-11",
                "2026-11-01", "2026-11-10", "125.50", "Agua potable", "Pendiente", null);
        HttpResponse<String> creadoRes = postJson("/api/v1/cargos", GSON.toJson(crear), token);
        assertEquals(201, creadoRes.statusCode(), creadoRes.body());
        CargoDetalleResponse creado = GSON.fromJson(creadoRes.body(), CargoDetalleResponse.class);
        assertEquals("125.50", creado.importe());
        assertEquals("125.50", creado.saldoPendiente());
        assertEquals("USD", creado.moneda());

        HttpResponse<String> getRes = get("/api/v1/cargos/" + creado.id(), token);
        assertEquals(200, getRes.statusCode());
        CargoDetalleResponse leido = GSON.fromJson(getRes.body(), CargoDetalleResponse.class);
        assertEquals(creado.version(), leido.version());

        CargoRequest editar = new CargoRequest(contrato.id(), "Servicio", "2026-11-01",
                "2026-11-01", "2026-11-12", "130.00", "Agua ajustada", "Pendiente", leido.version());
        HttpResponse<String> editRes = putJson("/api/v1/cargos/" + creado.id(), GSON.toJson(editar), token);
        assertEquals(200, editRes.statusCode(), editRes.body());
        CargoDetalleResponse editado = GSON.fromJson(editRes.body(), CargoDetalleResponse.class);
        assertEquals("130.00", editado.importe());
        assertTrue(editado.version() > leido.version());

        HttpResponse<String> conflicto = putJson("/api/v1/cargos/" + creado.id(), GSON.toJson(editar), token);
        assertEquals(409, conflicto.statusCode());
        assertEquals("CONFLICTO", error(conflicto).error().codigo());
    }

    @Test
    void historialCoincidenciasInquilinoYGarantiasFuncionanPorHttp() throws Exception {
        String tokenProp = login(nombrePropietario);
        String tokenAsis = login(nombreAsistente);
        ContratoResponse contrato = crearContratoBase(tokenProp);

        HttpResponse<String> histRes = get("/api/v1/inquilinos/" + contrato.inquilinoId() + "/historial", tokenAsis);
        assertEquals(200, histRes.statusCode(), histRes.body());
        HistorialInquilinoResponse historial = GSON.fromJson(histRes.body(), HistorialInquilinoResponse.class);
        assertEquals(1, historial.contratos().size());
        assertEquals("500.00", historial.contratos().getFirst().canon());

        HttpResponse<String> coinRes = get("/api/v1/inquilinos/coincidencias?identificacion=001-123456-0001A", tokenAsis);
        assertEquals(200, coinRes.statusCode(), coinRes.body());
        List<InquilinoResponse> coincidencias = GSON.fromJson(coinRes.body(),
                new TypeToken<List<InquilinoResponse>>() {}.getType());
        assertEquals(1, coincidencias.size());
        assertEquals(contrato.inquilinoId(), coincidencias.getFirst().id());

        HttpResponse<String> coinExcl = get("/api/v1/inquilinos/coincidencias?identificacion=001-123456-0001A&excluirId="
                + contrato.inquilinoId(), tokenAsis);
        assertEquals(200, coinExcl.statusCode());
        List<InquilinoResponse> sinCoincidencia = GSON.fromJson(coinExcl.body(),
                new TypeToken<List<InquilinoResponse>>() {}.getType());
        assertTrue(sinCoincidencia.isEmpty());

        HttpResponse<String> garRes = get("/api/v1/garantias", tokenAsis);
        assertEquals(200, garRes.statusCode(), garRes.body());
        List<GarantiaListadoItemResponse> garantias = GSON.fromJson(garRes.body(),
                new TypeToken<List<GarantiaListadoItemResponse>>() {}.getType());
        assertEquals(1, garantias.size());
        assertEquals(contrato.id(), garantias.getFirst().contratoId());
        assertEquals("500.00", garantias.getFirst().saldoActual());
    }

    @Test
    void eliminacionFisicaExigePropietarioYDevuelve409SiHayDependencias() throws Exception {
        String tokenProp = login(nombrePropietario);
        String tokenAsis = login(nombreAsistente);

        PropiedadResponse prop = crearPropiedad(tokenProp, "Edificio Delete");
        UnidadResponse unidad = crearUnidad(tokenProp, prop.id(), "D-1");
        InquilinoResponse inquilino = crearInquilino(tokenProp, "María López", "001-999999-0000B");

        // Asistente recibe 403 en las 4 rutas DELETE
        assertEquals(403, delete("/api/v1/propiedades/" + prop.id(), tokenAsis).statusCode());
        assertEquals(403, delete("/api/v1/unidades/" + unidad.id(), tokenAsis).statusCode());
        assertEquals(403, delete("/api/v1/inquilinos/" + inquilino.id(), tokenAsis).statusCode());
        assertEquals(403, delete("/api/v1/contratos/" + UUID.randomUUID(), tokenAsis).statusCode());

        // Propiedad con unidad devuelve 409
        HttpResponse<String> confProp = delete("/api/v1/propiedades/" + prop.id(), tokenProp);
        assertEquals(409, confProp.statusCode(), confProp.body());
        assertEquals("CONFLICTO", error(confProp).error().codigo());

        // Eliminar unidad, inquilino y propiedad sin dependencias -> 204
        assertEquals(204, delete("/api/v1/unidades/" + unidad.id(), tokenProp).statusCode());
        assertEquals(204, delete("/api/v1/inquilinos/" + inquilino.id(), tokenProp).statusCode());
        assertEquals(204, delete("/api/v1/propiedades/" + prop.id(), tokenProp).statusCode());
        assertEquals(404, get("/api/v1/propiedades/" + prop.id(), tokenProp).statusCode());
    }

    private ContratoResponse crearContratoBase(String token) throws Exception {
        PropiedadResponse prop = crearPropiedad(token, "Residencial Norte");
        UnidadResponse unidad = crearUnidad(token, prop.id(), "A-101");
        InquilinoResponse inq = crearInquilino(token, "Carlos Pérez", "001-123456-0001A");
        ContratoRequest req = new ContratoRequest(unidad.id(), inq.id(),
                "2026-10-01", "2027-10-01", "500.00", "USD", 5, "500.00", "Vigente", null);
        HttpResponse<String> res = postJson("/api/v1/contratos", GSON.toJson(req), token);
        assertEquals(201, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), ContratoResponse.class);
    }

    private PropiedadResponse crearPropiedad(String token, String nombre) throws Exception {
        PropiedadRequest req = new PropiedadRequest(nombre, "Managua", true,
                "Propietario", CORREO_PROPIETARIO, "88880000", null);
        HttpResponse<String> res = postJson("/api/v1/propiedades", GSON.toJson(req), token);
        assertEquals(201, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), PropiedadResponse.class);
    }

    private UnidadResponse crearUnidad(String token, String propiedadId, String codigo) throws Exception {
        UnidadRequest req = new UnidadRequest(propiedadId, codigo, "Unidad",
                "Apartamento", "Disponible", "500.00", "USD", null);
        HttpResponse<String> res = postJson("/api/v1/unidades", GSON.toJson(req), token);
        assertEquals(201, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), UnidadResponse.class);
    }

    private InquilinoResponse crearInquilino(String token, String nombre, String ident) throws Exception {
        InquilinoRequest req = new InquilinoRequest(nombre, ident, "88881111",
                "inq@latch.test", "Contacto", true, null);
        HttpResponse<String> res = postJson("/api/v1/inquilinos", GSON.toJson(req), token);
        assertEquals(201, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), InquilinoResponse.class);
    }

    private static String login(String nombre) throws Exception {
        HttpResponse<String> res = postJson("/api/v1/auth/login",
                GSON.toJson(new LoginRequest(nombre, new String(PASSWORD))), null);
        assertEquals(200, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), LoginResponse.class).token();
    }

    private static HttpResponse<String> get(String ruta, String token) throws Exception {
        var req = HttpRequest.newBuilder(URI.create(base + ruta)).timeout(Duration.ofSeconds(10)).GET();
        if (token != null) req.header("Authorization", "Bearer " + token);
        return cliente.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> postJson(String ruta, String cuerpo, String token) throws Exception {
        var req = HttpRequest.newBuilder(URI.create(base + ruta)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo, StandardCharsets.UTF_8));
        if (token != null) req.header("Authorization", "Bearer " + token);
        return cliente.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> putJson(String ruta, String cuerpo, String token) throws Exception {
        var req = HttpRequest.newBuilder(URI.create(base + ruta)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(cuerpo, StandardCharsets.UTF_8));
        if (token != null) req.header("Authorization", "Bearer " + token);
        return cliente.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> delete(String ruta, String token) throws Exception {
        var req = HttpRequest.newBuilder(URI.create(base + ruta)).timeout(Duration.ofSeconds(10)).DELETE();
        if (token != null) req.header("Authorization", "Bearer " + token);
        return cliente.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static ErrorApi.Cuerpo error(HttpResponse<String> respuesta) {
        return GSON.fromJson(respuesta.body(), ErrorApi.Cuerpo.class);
    }
}
