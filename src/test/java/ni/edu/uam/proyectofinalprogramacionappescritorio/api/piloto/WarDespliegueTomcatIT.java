package ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto;

import com.google.gson.Gson;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.PropiedadRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.PropiedadResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.ApiConfig;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.dto.DocumentoReporteResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.dto.GenerarReporteRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateUtil;
import ni.edu.uam.proyectofinalprogramacionappescritorio.contrato.SaludResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Rol;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Usuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.PasswordHasher;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.startup.Tomcat;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Despliega el archivo real {@code target/ROOT.war} en un servidor Apache Tomcat 11
 * escuchando exclusivamente en {@code 127.0.0.1} para validar contexto raíz y subcontexto,
 * filtros de seguridad, reportes PNG/PDF y ausencia total de JavaFX.
 */
class WarDespliegueTomcatIT {

    private static final Gson GSON = new Gson();
    private static final char[] CLAVE_ADMIN = "ClaveWarTomcat-2026".toCharArray();

    @Test
    void empaquetadoWarExcluyeJavaFxYTomcatEmbebidoEIncluyeContratoYPlantillas() throws Exception {
        Path war = resolverWar();
        assertTrue(Files.isRegularFile(war), "Debe existir target/ROOT.war empaquetado");

        List<String> libs = new ArrayList<>();
        List<String> plantillas = new ArrayList<>();
        String dto = "WEB-INF/classes/" + LoginResponse.class.getName().replace('.', '/') + ".class";
        try (ZipFile zip = new ZipFile(war.toFile())) {
            assertNotNull(zip.getEntry(dto), "ROOT.war debe incluir los DTO HTTP");
            Enumeration<? extends ZipEntry> entradas = zip.entries();
            while (entradas.hasMoreElements()) {
                String nombre = entradas.nextElement().getName();
                if (nombre.startsWith("WEB-INF/lib/") && nombre.endsWith(".jar")) {
                    libs.add(nombre);
                } else if (nombre.startsWith("WEB-INF/classes/reportes/") && nombre.endsWith(".jrxml")) {
                    plantillas.add(nombre);
                }
            }
        }

        assertTrue(libs.stream().noneMatch(l -> l.contains("/latch-contrato-")),
                "ROOT.war debe incluir sus DTO sin depender de un JAR separado");
        assertTrue(libs.stream().noneMatch(l -> l.contains("javafx-")),
                "ROOT.war no debe incluir dependencias JavaFX: " + libs);
        assertTrue(libs.stream().noneMatch(l -> l.contains("tomcat-embed-")
                        || l.contains("spring-boot-tomcat-")
                        || l.contains("spring-boot-starter-tomcat")),
                "ROOT.war debe excluir Tomcat embebido (provided): " + libs);
        assertEquals(19, plantillas.size(), "Deben incluirse las 19 plantillas JRXML: " + plantillas);
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("javafx.application.Application"));
    }

    @Test
    void despliegaWarRealEnRaizYValidaSaludSeguridadCatalogosYReportes() throws Exception {
        ejecutarEnTomcat("", (puerto, baseUrl, client) -> {
            HttpResponse<String> salud = client.send(HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/salud"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, salud.statusCode());
            assertEquals("no-store", salud.headers().firstValue("Cache-Control").orElse(null));
            assertEquals("nosniff", salud.headers().firstValue("X-Content-Type-Options").orElse(null));
            assertTrue(salud.headers().firstValue("Access-Control-Allow-Origin").isEmpty(),
                    "No debe emitir cabeceras CORS");
            SaludResponse saludJson = GSON.fromJson(salud.body(), SaludResponse.class);
            assertEquals("OK", saludJson.estado());
            assertEquals("America/Managua", saludJson.zona());

            // Host inválido rechazado antes de MVC
            try (Socket s = new Socket(ApiConfig.HOST_LOCAL, puerto);
                 OutputStream out = s.getOutputStream();
                 InputStream in = s.getInputStream()) {
                String raw = "GET /api/v1/salud HTTP/1.1\r\nHost: evil.example:" + puerto
                        + "\r\nConnection: close\r\n\r\n";
                out.write(raw.getBytes(StandardCharsets.US_ASCII));
                out.flush();
                String resp = new String(in.readAllBytes(), StandardCharsets.US_ASCII);
                assertTrue(resp.startsWith("HTTP/1.1 400"), "Respuesta inesperada para Host inválido: " + resp);
            }

            LoginResponse sesion = login(client, baseUrl);
            assertNotNull(sesion.token());

            PropiedadResponse prop = postJson(client, baseUrl + "/api/v1/propiedades", sesion.token(),
                    new PropiedadRequest("Torre WAR", "Managua", true, "Ana", "ana@latch.test", "8888", null),
                    201, PropiedadResponse.class);
            assertEquals("Torre WAR", prop.nombre());

            GenerarReporteRequest repReq = new GenerarReporteRequest(
                    "PROPIEDADES_UNIDADES", null, null, null, null,
                    null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null);
            DocumentoReporteResponse doc = postJson(client, baseUrl + "/api/v1/reportes/generar", sesion.token(),
                    repReq, 201, DocumentoReporteResponse.class);
            assertTrue(doc.totalPaginas() >= 1);

            HttpResponse<byte[]> png = client.send(HttpRequest.newBuilder(URI.create(
                            baseUrl + "/api/v1/reportes/documentos/" + doc.documentoId() + "/paginas/0?escala=1.0"))
                    .header("Authorization", "Bearer " + sesion.token())
                    .GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, png.statusCode());
            assertEquals("image/png", png.headers().firstValue("Content-Type").orElse(""));
            assertTrue(png.body().length > 100);
            assertEquals((byte) 0x89, png.body()[0]);
            assertEquals((byte) 'P', png.body()[1]);

            HttpResponse<byte[]> pdf = client.send(HttpRequest.newBuilder(URI.create(
                            baseUrl + "/api/v1/reportes/documentos/" + doc.documentoId() + "/pdf"))
                    .header("Authorization", "Bearer " + sesion.token())
                    .GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, pdf.statusCode());
            assertTrue(new String(pdf.body(), 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"));
        });
    }

    @Test
    void despliegaWarRealBajoSubcontextoLatchApi() throws Exception {
        ejecutarEnTomcat("/latch-api", (puerto, baseUrl, client) -> {
            HttpResponse<String> salud = client.send(HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/salud"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, salud.statusCode());
            assertEquals("OK", GSON.fromJson(salud.body(), SaludResponse.class).estado());

            LoginResponse sesion = login(client, baseUrl);
            HttpResponse<String> metricas = client.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/dashboard/metricas"))
                            .header("Authorization", "Bearer " + sesion.token())
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, metricas.statusCode());
        });
    }

    @FunctionalInterface
    private interface VerificadorDespliegue {
        void verificar(int puerto, String baseUrl, HttpClient client) throws Exception;
    }

    private static void ejecutarEnTomcat(String contextPath, VerificadorDespliegue verificador)
            throws Exception {
        deshabilitarCacheJar();
        Path workDir = Files.createTempDirectory("latch-war-it-");
        Path war = resolverWar();
        Path dbFile = workDir.resolve("war_db").toAbsolutePath();
        String jdbcUrl = "jdbc:h2:file:" + dbFile.toString().replace("\\", "/") + ";MODE=PostgreSQL";
        sembrarUsuario(jdbcUrl);

        Path adjuntosDir = workDir.resolve("adjuntos");
        Files.createDirectories(adjuntosDir);

        Map<String, String> prev = fijarPropiedades(Map.of(
                "latch.war.test.driver.unused", "",
                "latch.war.test.jdbc.driver", "org.h2.Driver",
                "latch.war.test.jdbc.url", jdbcUrl,
                "latch.war.test.jdbc.user", "sa",
                "latch.war.test.jdbc.password", "",
                "latch.war.test.schema.mode", "validate",
                "latch.war.adjuntos.dir", adjuntosDir.toAbsolutePath().toString()
        ));

        Tomcat tomcat = new Tomcat();
        ClassLoader webappClassLoader = null;
        try {
            Path tomcatBase = workDir.resolve("tomcat-base");
            Path webapps = workDir.resolve("webapps");
            Path docBase = workDir.resolve("despliegue");
            Files.createDirectories(tomcatBase);
            Files.createDirectories(webapps);
            Files.createDirectories(docBase);
            descomprimirWar(war, docBase);

            tomcat.setBaseDir(tomcatBase.toAbsolutePath().toString());
            tomcat.getHost().setAppBase(webapps.toAbsolutePath().toString());
            Connector conector = new Connector("HTTP/1.1");
            conector.setPort(0);
            conector.setProperty("address", ApiConfig.HOST_LOCAL);
            tomcat.setConnector(conector);

            StandardContext ctx = (StandardContext) tomcat.addWebapp(contextPath, docBase.toAbsolutePath().toString());
            ctx.setParentClassLoader(crearPadreContenedorAislado());
            tomcat.start();
            if (ctx.getLoader() != null) {
                webappClassLoader = ctx.getLoader().getClassLoader();
            }

            int puerto = tomcat.getConnector().getLocalPort();
            String baseUrl = "http://" + ApiConfig.HOST_LOCAL + ":" + puerto + contextPath;
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            verificador.verificar(puerto, baseUrl, client);
        } finally {
            try {
                tomcat.stop();
            } finally {
                try {
                    tomcat.destroy();
                } finally {
                    if (webappClassLoader instanceof AutoCloseable c) {
                        try {
                            c.close();
                        } catch (Exception ignored) {
                        }
                    }
                    restaurarPropiedades(prev);
                    System.gc();
                    borrarDirectorioMejorEsfuerzo(workDir);
                }
            }
        }
    }

    private static void deshabilitarCacheJar() {
        try {
            new URL("jar:file://localhost/dummy.jar!/").openConnection().setDefaultUseCaches(false);
        } catch (IOException ignored) {
        }
    }

    private static void borrarDirectorioMejorEsfuerzo(Path dir) {
        try (var rutas = Files.walk(dir)) {
            rutas.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    p.toFile().deleteOnExit();
                }
            });
        } catch (IOException ignored) {
        }
    }

    private static void sembrarUsuario(String jdbcUrl) {
        Properties props = new Properties();
        props.setProperty("hibernate.connection.driver_class", "org.h2.Driver");
        props.setProperty("hibernate.connection.url", jdbcUrl);
        props.setProperty("hibernate.connection.username", "sa");
        props.setProperty("hibernate.connection.password", "");
        props.setProperty("hibernate.hbm2ddl.auto", "update");
        props.setProperty("hibernate.jdbc.time_zone", "UTC");
        try (SessionFactory factory = HibernateUtil.construir(props)) {
            HibernateTransactions tx = new HibernateTransactions(factory);
            String hash = new PasswordHasher().crear(CLAVE_ADMIN);
            tx.ejecutar(session -> {
                session.persist(new Usuario("war-admin", hash, Rol.PROPIETARIO));
                return null;
            });
        }
    }

    private static LoginResponse login(HttpClient client, String baseUrl) throws Exception {
        return postJson(client, baseUrl + "/api/v1/auth/login", null,
                new LoginRequest("war-admin", new String(CLAVE_ADMIN), null),
                200, LoginResponse.class);
    }

    private static <T> T postJson(HttpClient client, String url, String bearer, Object body,
                                  int expectedStatus, Class<T> type) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8));
        if (bearer != null) {
            req.header("Authorization", "Bearer " + bearer);
        }
        HttpResponse<String> resp = client.send(req.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(expectedStatus, resp.statusCode(), "Cuerpo inesperado en " + url + ": " + resp.body());
        return GSON.fromJson(resp.body(), type);
    }

    private static void descomprimirWar(Path war, Path destino) throws IOException {
        try (ZipFile zip = new ZipFile(war.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                Path objetivo = destino.resolve(entry.getName()).normalize();
                if (!objetivo.startsWith(destino)) {
                    throw new IOException("Entrada fuera de destino: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(objetivo);
                } else {
                    Files.createDirectories(objetivo.getParent());
                    try (InputStream in = zip.getInputStream(entry)) {
                        Files.copy(in, objetivo);
                    }
                }
            }
        }
    }

    private static ClassLoader crearPadreContenedorAislado() {
        ClassLoader base = WarDespliegueTomcatIT.class.getClassLoader();
        return new ClassLoader(base) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("ni.edu.uam.proyectofinalprogramacionappescritorio.")
                        || name.startsWith("org.springframework.")
                        || name.startsWith("org.hibernate.")
                        || name.startsWith("net.sf.jasperreports.")
                        || name.startsWith("org.bouncycastle.")
                        || name.startsWith("com.google.gson.")) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }

            @Override
            public java.net.URL getResource(String name) {
                if (ocultarRecursoPadre(name)) return null;
                return super.getResource(name);
            }

            @Override
            public Enumeration<java.net.URL> getResources(String name) throws IOException {
                if (ocultarRecursoPadre(name)) return java.util.Collections.emptyEnumeration();
                return super.getResources(name);
            }

            private boolean ocultarRecursoPadre(String name) {
                return name.startsWith("META-INF/spring")
                        || name.equals("META-INF/services/jakarta.servlet.ServletContainerInitializer")
                        || name.startsWith("reportes/");
            }
        };
    }

    private static Path resolverWar() {
        Path local = Path.of("target", "ROOT.war");
        if (Files.isRegularFile(local)) {
            return local;
        }
        return Path.of("latch-api", "target", "ROOT.war");
    }

    private static Map<String, String> fijarPropiedades(Map<String, String> nuevas) {
        Map<String, String> prev = new HashMap<>();
        for (Map.Entry<String, String> e : nuevas.entrySet()) {
            prev.put(e.getKey(), System.getProperty(e.getKey()));
            if (e.getValue().isEmpty() && e.getKey().endsWith(".unused")) continue;
            System.setProperty(e.getKey(), e.getValue());
        }
        return prev;
    }

    private static void restaurarPropiedades(Map<String, String> prev) {
        for (Map.Entry<String, String> e : prev.entrySet()) {
            if (e.getValue() == null) {
                System.clearProperty(e.getKey());
            } else {
                System.setProperty(e.getKey(), e.getValue());
            }
        }
    }
}
