package ni.edu.uam.proyectofinalprogramacionappescritorio.api;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.admin.dto.*;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.adjuntos.dto.DocumentoAdjuntoResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.CambiarPasswordRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.CambiarPasswordResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.PropiedadRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.PropiedadResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.UnidadRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.UnidadResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.LectorCuerpo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.dto.ErrorApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto.ServidorSpringPrueba;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateUtil;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Rol;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Usuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AlmacenAdjuntos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.MotorBaseRespaldo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.MotorH2Respaldo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.PasswordHasher;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ApiAdminYAdjuntosTest {
    private static final char[] PASSWORD = "ClaveSintetica-2026".toCharArray();
    private static final byte[] PDF_MINIMO = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF\n"
            .getBytes(StandardCharsets.US_ASCII);
    private static final Gson GSON = new Gson();

    @TempDir
    static Path tempDir;

    private static SessionFactory factory;
    private static ServidorSpringPrueba servidor;
    private static HttpClient cliente;
    private static String base;
    private static String nombrePropietario;
    private static String nombreAsistente;

    @BeforeAll
    static void iniciar() throws Exception {
        String url = "jdbc:h2:mem:latch_api_admin_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        Properties p = new Properties();
        p.setProperty("hibernate.connection.driver_class", "org.h2.Driver");
        p.setProperty("hibernate.connection.url", url);
        p.setProperty("hibernate.connection.username", "sa");
        p.setProperty("hibernate.connection.password", "");
        p.setProperty("hibernate.hbm2ddl.auto", "create-drop");
        p.setProperty("hibernate.jdbc.time_zone", "UTC");
        p.setProperty("hibernate.show_sql", "false");

        factory = HibernateUtil.construir(p);
        HibernateTransactions tx = new HibernateTransactions(factory);
        String hash = new PasswordHasher().crear(PASSWORD);
        nombrePropietario = "admin-prop-" + UUID.randomUUID().toString().substring(0, 8);
        nombreAsistente = "admin-asis-" + UUID.randomUUID().toString().substring(0, 8);
        tx.ejecutar(session -> {
            session.persist(new Usuario(nombrePropietario, hash, Rol.PROPIETARIO));
            session.persist(new Usuario(nombreAsistente, hash, Rol.ASISTENTE));
            return null;
        });
        SesionUsuario.cerrarSesion();

        AlmacenAdjuntos almacen = new AlmacenAdjuntos(tempDir.resolve("adjuntos"));
        MotorH2Respaldo motor = new MotorH2Respaldo(new MotorBaseRespaldo.ConexionJdbc(url, "sa", new char[0]));
        servidor = new ServidorSpringPrueba(factory, almacen, motor);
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

    @Test
    void gestionaUsuariosPermisosYDesbloqueoDeIntentos() throws Exception {
        String tokenProp = autenticar(nombrePropietario, PASSWORD);
        String tokenAsis = autenticar(nombreAsistente, PASSWORD);

        // Asistente no puede listar usuarios ni acceder a configuración/auditoría admin
        HttpResponse<String> asisUsuarios = get("/api/v1/usuarios", tokenAsis);
        assertEquals(403, asisUsuarios.statusCode());
        assertEquals(403, get("/api/v1/admin/emisor", tokenAsis).statusCode());
        assertEquals(403, get("/api/v1/admin/parametros", tokenAsis).statusCode());
        assertEquals(403, get("/api/v1/admin/auditoria", tokenAsis).statusCode());
        // Pero sí puede consultar minutos de inactividad (operativo)
        HttpResponse<String> inactAsis = get("/api/v1/configuracion/inactividad", tokenAsis);
        assertEquals(200, inactAsis.statusCode());
        assertTrue(GSON.fromJson(inactAsis.body(), InactividadResponse.class).minutos() >= 1);

        // Crear usuario
        String nuevoNombre = "op-" + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> creadoRes = postJson("/api/v1/usuarios", tokenProp,
                new CrearUsuarioRequest(nuevoNombre, new String(PASSWORD), "ASISTENTE"));
        assertEquals(201, creadoRes.statusCode());
        UsuarioResponse creado = GSON.fromJson(creadoRes.body(), UsuarioResponse.class);
        assertEquals(nuevoNombre, creado.nombre());
        assertEquals("ASISTENTE", creado.rol());
        assertTrue(creado.activo());

        // Login paralelo y cambio de rol revoca token previo
        String tokenNuevo = autenticar(nuevoNombre, PASSWORD);
        assertEquals(200, get("/api/v1/configuracion/inactividad", tokenNuevo).statusCode());

        HttpResponse<String> rolRes = postJson("/api/v1/usuarios/" + creado.id() + "/rol", tokenProp,
                new CambiarRolRequest("PROPIETARIO"));
        assertEquals(200, rolRes.statusCode());
        assertEquals("PROPIETARIO", GSON.fromJson(rolRes.body(), UsuarioResponse.class).rol());
        assertEquals(401, get("/api/v1/configuracion/inactividad", tokenNuevo).statusCode());

        // Restablecer password marca debeCambiarPassword y revoca sesiones
        String tokenNuevo2 = autenticar(nuevoNombre, PASSWORD);
        char[] claveTemp = "Temporal-9876".toCharArray();
        HttpResponse<String> resetRes = postJson("/api/v1/usuarios/" + creado.id() + "/restablecer-password",
                tokenProp, new RestablecerPasswordRequest(new String(claveTemp)));
        assertEquals(200, resetRes.statusCode());
        assertTrue(GSON.fromJson(resetRes.body(), UsuarioResponse.class).debeCambiarPassword());
        assertEquals(401, get("/api/v1/configuracion/inactividad", tokenNuevo2).statusCode());

        // Login con clave temporal exige nuevaPassword (409) y luego completa con LoginRequest de 3 args
        assertEquals(409, postJson("/api/v1/auth/login", null,
                new LoginRequest(nuevoNombre, new String(claveTemp))).statusCode());
        char[] claveIntermedia = "Intermedia-2026!".toCharArray();
        HttpResponse<String> loginCambio = postJson("/api/v1/auth/login", null,
                new LoginRequest(nuevoNombre, new String(claveTemp), new String(claveIntermedia)));
        assertEquals(200, loginCambio.statusCode(), loginCambio.body());
        String tokenPostReset = GSON.fromJson(loginCambio.body(), LoginResponse.class).token();

        // Cambiar contraseña propia rota token e invalida sesión previa
        char[] claveDef = "Definitiva-2026!".toCharArray();
        assertEquals(422, postJson("/api/v1/auth/cambiar-password", tokenPostReset,
                new CambiarPasswordRequest("Incorrecta", new String(claveDef))).statusCode());

        HttpResponse<String> cambioRes = postJson("/api/v1/auth/cambiar-password", tokenPostReset,
                new CambiarPasswordRequest(new String(claveIntermedia), new String(claveDef)));
        assertEquals(200, cambioRes.statusCode());
        CambiarPasswordResponse cambiada = GSON.fromJson(cambioRes.body(), CambiarPasswordResponse.class);
        assertNotNull(cambiada.token());
        assertFalse(cambiada.token().isBlank());
        assertEquals(401, get("/api/v1/configuracion/inactividad", tokenPostReset).statusCode());
        assertEquals(200, get("/api/v1/configuracion/inactividad", cambiada.token()).statusCode());

        // Bloqueo por 5 fallos y desbloqueo por administrador (429 Too Many Requests)
        for (int i = 0; i < 5; i++) {
            HttpResponse<String> fallo = postJson("/api/v1/auth/login", null,
                    new LoginRequest(nuevoNombre, "MalaClave-" + i));
            assertTrue(fallo.statusCode() == 401 || fallo.statusCode() == 429);
        }
        assertEquals(429, postJson("/api/v1/auth/login", null,
                new LoginRequest(nuevoNombre, new String(claveDef))).statusCode());

        HttpResponse<String> desbloqueo = postJson("/api/v1/usuarios/" + creado.id() + "/desbloquear", tokenProp, null);
        assertEquals(204, desbloqueo.statusCode());
        assertNotNull(autenticar(nuevoNombre, claveDef));

        // Desactivar y reactivar usuario
        HttpResponse<String> desactRes = patchJson("/api/v1/usuarios/" + creado.id() + "/estado", tokenProp,
                new CambiarEstadoUsuarioRequest(false));
        assertEquals(200, desactRes.statusCode());
        assertFalse(GSON.fromJson(desactRes.body(), UsuarioResponse.class).activo());
        assertEquals(401, get("/api/v1/configuracion/inactividad", cambiada.token()).statusCode());

        HttpResponse<String> reactRes = patchJson("/api/v1/usuarios/" + creado.id() + "/estado", tokenProp,
                new CambiarEstadoUsuarioRequest(true));
        assertEquals(200, reactRes.statusCode());
        assertTrue(GSON.fromJson(reactRes.body(), UsuarioResponse.class).activo());

        // Listado incluye al usuario creado
        HttpResponse<String> listaRes = get("/api/v1/usuarios", tokenProp);
        assertEquals(200, listaRes.statusCode());
        List<UsuarioResponse> usuarios = GSON.fromJson(listaRes.body(),
                new TypeToken<List<UsuarioResponse>>() { }.getType());
        assertTrue(usuarios.stream().anyMatch(u -> nuevoNombre.equals(u.nombre())));
    }

    @Test
    void gestionaEmisorParametrosYAuditoria() throws Exception {
        String tokenProp = autenticar(nombrePropietario, PASSWORD);

        HttpResponse<String> putEmisor = putJson("/api/v1/admin/emisor", tokenProp,
                new PerfilEmisorRequest("Inmobiliaria Latch S.A.", "J0310000012345",
                        "Managua, Centro", "2255-0000", "facturacion@latch.ni", "Alta inicial"));
        assertEquals(200, putEmisor.statusCode());

        HttpResponse<String> getEmisor = get("/api/v1/admin/emisor", tokenProp);
        assertEquals(200, getEmisor.statusCode());
        PerfilEmisorResponse emisor = GSON.fromJson(getEmisor.body(), PerfilEmisorResponse.class);
        assertTrue(emisor.configurado());
        assertEquals("Inmobiliaria Latch S.A.", emisor.nombre());

        HttpResponse<String> regParam = postJson("/api/v1/admin/parametros", tokenProp,
                new RegistrarParametroRequest("minutos_inactividad", "12", null, "Ajuste operativo"));
        assertEquals(201, regParam.statusCode());
        ParametroHistorialResponse param = GSON.fromJson(regParam.body(), ParametroHistorialResponse.class);
        assertEquals("12", param.valor());

        HttpResponse<String> listaParams = get("/api/v1/admin/parametros?clave=minutos_inactividad", tokenProp);
        assertEquals(200, listaParams.statusCode());
        List<ParametroHistorialResponse> historial = GSON.fromJson(listaParams.body(),
                new TypeToken<List<ParametroHistorialResponse>>() { }.getType());
        assertFalse(historial.isEmpty());

        assertEquals(12, GSON.fromJson(get("/api/v1/configuracion/inactividad", tokenProp).body(),
                InactividadResponse.class).minutos());

        HttpResponse<String> audRes = get("/api/v1/admin/auditoria?limite=20", tokenProp);
        assertEquals(200, audRes.statusCode());
        List<AuditoriaRegistroResponse> registros = GSON.fromJson(audRes.body(),
                new TypeToken<List<AuditoriaRegistroResponse>>() { }.getType());
        assertFalse(registros.isEmpty());
    }

    @Test
    void gestionaAdjuntosBinariosYValidaTamanoYMagicBytes() throws Exception {
        String tokenProp = autenticar(nombrePropietario, PASSWORD);
        String tokenAsis = autenticar(nombreAsistente, PASSWORD);

        // Sembrar propiedad y unidad para probar UNIDAD_FOTO y PROPIEDAD_DOC
        HttpResponse<String> propRes = postJson("/api/v1/propiedades", tokenProp,
                new PropiedadRequest("Residencial Norte", "Managua", true,
                        "Propietario", "prop@latch.test", "88880000", null));
        assertEquals(201, propRes.statusCode(), propRes.body());
        String propiedadId = GSON.fromJson(propRes.body(), PropiedadResponse.class).id();

        HttpResponse<String> uniRes = postJson("/api/v1/unidades", tokenProp,
                new UnidadRequest(propiedadId, "U-10", "Apartamento U-10",
                        "Apartamento", "Disponible", "500.00", "USD", null));
        assertEquals(201, uniRes.statusCode(), uniRes.body());
        String unidadId = GSON.fromJson(uniRes.body(), UnidadResponse.class).id();

        byte[] png = crearPngMinimo();

        // Guardar perfil emisor primero (requisito para adjuntar EMISOR_LOGO)
        assertEquals(200, putJson("/api/v1/admin/emisor", tokenProp,
                new PerfilEmisorRequest("Emisor Adjuntos S.A.", "J0310000099999",
                        "Managua", "2255-1111", "emisor@latch.ni", "Perfil para logotipo")).statusCode());

        // Subir logotipo emisor
        HttpResponse<String> logoRes = postBinario("/api/v1/adjuntos", tokenProp,
                "EMISOR_LOGO", null, "logo.png", "application/octet-stream", png);
        assertEquals(201, logoRes.statusCode());
        DocumentoAdjuntoResponse logo = GSON.fromJson(logoRes.body(), DocumentoAdjuntoResponse.class);
        assertEquals("image/png", logo.mime());

        // Subir foto de unidad y documento PDF de propiedad
        HttpResponse<String> fotoRes = postBinario("/api/v1/adjuntos", tokenProp,
                "UNIDAD_FOTO", unidadId, "fachada.png", "application/octet-stream", png);
        assertEquals(201, fotoRes.statusCode());
        DocumentoAdjuntoResponse foto = GSON.fromJson(fotoRes.body(), DocumentoAdjuntoResponse.class);

        HttpResponse<String> docRes = postBinario("/api/v1/adjuntos", tokenProp,
                "PROPIEDAD_DOC", propiedadId, "escritura.pdf", "application/octet-stream", PDF_MINIMO);
        assertEquals(201, docRes.statusCode());
        DocumentoAdjuntoResponse doc = GSON.fromJson(docRes.body(), DocumentoAdjuntoResponse.class);
        assertEquals("application/pdf", doc.mime());

        // Listar y descargar binario
        HttpResponse<String> listDocRes = get("/api/v1/adjuntos?entidad=PROPIEDAD_DOC&entidadId=" + propiedadId,
                tokenAsis);
        assertEquals(200, listDocRes.statusCode());
        List<DocumentoAdjuntoResponse> docs = GSON.fromJson(listDocRes.body(),
                new TypeToken<List<DocumentoAdjuntoResponse>>() { }.getType());
        assertEquals(1, docs.size());

        HttpResponse<byte[]> dlRes = getBytes("/api/v1/adjuntos/" + doc.id() + "/contenido", tokenAsis);
        assertEquals(200, dlRes.statusCode());
        assertArrayEquals(PDF_MINIMO, dlRes.body());
        assertEquals("application/pdf", dlRes.headers().firstValue("Content-Type").orElse(""));
        assertEquals("no-store", dlRes.headers().firstValue("Cache-Control").orElse(""));
        assertEquals("nosniff", dlRes.headers().firstValue("X-Content-Type-Options").orElse(""));

        // Asistente no puede desactivar logotipo emisor (403), propietario sí desactiva foto de unidad (204)
        assertEquals(403, delete("/api/v1/adjuntos/" + logo.id(), tokenAsis).statusCode());
        assertEquals(204, delete("/api/v1/adjuntos/" + foto.id(), tokenProp).statusCode());
        List<DocumentoAdjuntoResponse> fotosPost = GSON.fromJson(
                get("/api/v1/adjuntos?entidad=UNIDAD_FOTO&entidadId=" + unidadId, tokenProp).body(),
                new TypeToken<List<DocumentoAdjuntoResponse>>() { }.getType());
        assertTrue(fotosPost.isEmpty());

        // Rechaza Content-Type distinto a application/octet-stream -> 415
        assertEquals(415, postBinario("/api/v1/adjuntos", tokenProp,
                "EMISOR_LOGO", null, "logo.png", "image/png", png).statusCode());

        // Rechaza magic bytes falsos -> 422
        assertEquals(422, postBinario("/api/v1/adjuntos", tokenProp,
                "EMISOR_LOGO", null, "falso.png", "application/octet-stream",
                "NO_ES_PNG_NI_PDF".getBytes(StandardCharsets.UTF_8)).statusCode());

        // Rechaza binario > 5 MiB -> 413
        byte[] enorme = new byte[LectorCuerpo.LIMITE_BINARIO_BYTES + 16];
        HttpResponse<String> grandeRes = postBinario("/api/v1/adjuntos", tokenProp,
                "EMISOR_LOGO", null, "grande.png", "application/octet-stream", enorme);
        assertEquals(413, grandeRes.statusCode());
        assertNotNull(GSON.fromJson(grandeRes.body(), ErrorApi.Cuerpo.class).error().codigo());
    }

    private static byte[] crearPngMinimo() throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static String autenticar(String usuario, char[] clave) throws Exception {
        HttpResponse<String> res = postJson("/api/v1/auth/login", null, new LoginRequest(usuario, new String(clave)));
        assertEquals(200, res.statusCode(), () -> "Login falló: " + res.body());
        return GSON.fromJson(res.body(), LoginResponse.class).token();
    }

    private static HttpResponse<String> get(String ruta, String token) throws Exception {
        return cliente.send(conAuth(HttpRequest.newBuilder(URI.create(base + ruta)).GET(), token).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<byte[]> getBytes(String ruta, String token) throws Exception {
        return cliente.send(conAuth(HttpRequest.newBuilder(URI.create(base + ruta)).GET(), token).build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    private static HttpResponse<String> postJson(String ruta, String token, Object cuerpo) throws Exception {
        String json = cuerpo == null ? "" : GSON.toJson(cuerpo);
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + ruta))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        return cliente.send(conAuth(req, token).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> putJson(String ruta, String token, Object cuerpo) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + ruta))
                .header("Content-Type", "application/json; charset=utf-8")
                .PUT(HttpRequest.BodyPublishers.ofString(GSON.toJson(cuerpo), StandardCharsets.UTF_8));
        return cliente.send(conAuth(req, token).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> patchJson(String ruta, String token, Object cuerpo) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + ruta))
                .header("Content-Type", "application/json; charset=utf-8")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(GSON.toJson(cuerpo), StandardCharsets.UTF_8));
        return cliente.send(conAuth(req, token).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> postBinario(String ruta, String token, String entidad, String entidadId,
                                                    String nombreArchivo, String contentType, byte[] bytes)
            throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + ruta))
                .header("Content-Type", contentType)
                .header("X-Entidad", entidad)
                .header("X-Nombre-Archivo", nombreArchivo)
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes));
        if (entidadId != null) {
            req.header("X-Entidad-Id", entidadId);
        }
        return cliente.send(conAuth(req, token).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> delete(String ruta, String token) throws Exception {
        return cliente.send(conAuth(HttpRequest.newBuilder(URI.create(base + ruta)).DELETE(), token).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpRequest.Builder conAuth(HttpRequest.Builder req, String token) {
        if (token != null) {
            req.header("Authorization", "Bearer " + token);
        }
        return req;
    }
}
