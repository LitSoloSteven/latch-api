package ni.edu.uam.proyectofinalprogramacionappescritorio.api;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.admin.dto.*;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.auth.dto.LoginResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.catalogos.dto.*;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.comun.dto.ErrorApi;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.CargoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.PagoDetalleResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.pagos.dto.PagoRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.piloto.ServidorSpringPrueba;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.dto.DocumentoReporteResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.dto.GenerarReporteRequest;
import ni.edu.uam.proyectofinalprogramacionappescritorio.api.reportes.dto.ReciboBusquedaItemResponse;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateTransactions;
import ni.edu.uam.proyectofinalprogramacionappescritorio.config.HibernateUtil;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Cargo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.ConsecutivoRecibo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.GastoPropiedad;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Pago;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Recibo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Rol;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.SolicitudMantenimiento;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.TipoCambio;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Unidad;
import ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Usuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.AlmacenAdjuntos;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.MotorBaseRespaldo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.MotorH2Respaldo;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.RestauracionException;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.SesionUsuario;
import ni.edu.uam.proyectofinalprogramacionappescritorio.util.PasswordHasher;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

class ApiReportesYRespaldosTest {
    private static final char[] PASSWORD = "ClaveSintetica-2026".toCharArray();
    private static final char[] CLAVE_RESPALDO = "ClaveRespaldo-2026!".toCharArray();
    private static final Gson GSON = new Gson();

    @TempDir
    static Path tempDir;

    private static String urlOrigen;
    private static String urlAislada;
    private static SessionFactory factory;
    private static ServidorSpringPrueba servidor;
    private static HttpClient cliente;
    private static String base;
    private static String nombrePropietario;
    private static String nombreAsistente;
    private static String contratoId;
    private static long numeroReciboSembrado;

    @BeforeAll
    static void iniciar() throws Exception {
        String sufijo = UUID.randomUUID().toString().replace("-", "");
        urlOrigen = "jdbc:h2:mem:latch_api_rep_orig_" + sufijo + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        urlAislada = "jdbc:h2:mem:latch_api_rep_dest_" + sufijo + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

        Properties p = new Properties();
        p.setProperty("hibernate.connection.driver_class", "org.h2.Driver");
        p.setProperty("hibernate.connection.url", urlOrigen);
        p.setProperty("hibernate.connection.username", "sa");
        p.setProperty("hibernate.connection.password", "");
        p.setProperty("hibernate.hbm2ddl.auto", "create-drop");
        p.setProperty("hibernate.jdbc.time_zone", "UTC");
        p.setProperty("hibernate.show_sql", "false");

        factory = HibernateUtil.construir(p);
        HibernateTransactions tx = new HibernateTransactions(factory);
        String hash = new PasswordHasher().crear(PASSWORD);
        nombrePropietario = "rep-prop-" + UUID.randomUUID().toString().substring(0, 8);
        nombreAsistente = "rep-asis-" + UUID.randomUUID().toString().substring(0, 8);

        LocalDate hoy = LocalDate.now();
        tx.ejecutar(session -> {
            session.persist(new Usuario(nombrePropietario, hash, Rol.PROPIETARIO));
            session.persist(new Usuario(nombreAsistente, hash, Rol.ASISTENTE));
            session.persist(TipoCambio.informativa(hoy, new BigDecimal("36.6243"), "MANUAL", Instant.now()));
            if (session.find(ConsecutivoRecibo.class, (short) 1) == null) {
                session.persist(new ConsecutivoRecibo((short) 1, 100L));
            }
            return null;
        });
        SesionUsuario.cerrarSesion();

        AlmacenAdjuntos almacen = new AlmacenAdjuntos(tempDir.resolve("adjuntos-origen"));
        MotorH2Respaldo motor = new MotorH2Respaldo(new MotorBaseRespaldo.ConexionJdbc(urlOrigen, "sa", new char[0]));
        servidor = new ServidorSpringPrueba(factory, almacen, motor);
        base = servidor.urlBase();
        cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

        String tokenProp = autenticar(nombrePropietario);

        // Sembrar catálogo, contrato, cargo, pago (con recibo) y logotipo vía HTTP
        PropiedadResponse prop = crearProp(tokenProp);
        UnidadResponse unidad = crearUnidad(tokenProp, prop.id());
        InquilinoResponse inq = crearInquilino(tokenProp);
        ContratoResponse contrato = crearContrato(tokenProp, unidad.id(), inq.id(), hoy);
        contratoId = contrato.id();

        HttpResponse<String> cargoRes = postJson("/api/v1/cargos", tokenProp,
                new CargoRequest(contratoId, "Servicio", hoy.withDayOfMonth(1).toString().substring(0, 7),
                        hoy.toString(), hoy.plusDays(5).toString(), "500.00", "Cargo inicial", "Pendiente", null));
        assertEquals(201, cargoRes.statusCode(), cargoRes.body());

        HttpResponse<String> pagoRes = cliente.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/pagos"))
                        .header("Authorization", "Bearer " + tokenProp)
                        .header("Content-Type", "application/json; charset=utf-8")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(new PagoRequest(
                                contratoId, hoy.toString(), "USD", "500.00", "Transferencia",
                                "REF-991", null, "Pago prueba", true)), StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(201, pagoRes.statusCode(), pagoRes.body());
        numeroReciboSembrado = GSON.fromJson(pagoRes.body(), PagoDetalleResponse.class).numeroRecibo();

        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        HttpResponse<String> emisorRes = cliente.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/admin/emisor"))
                        .header("Authorization", "Bearer " + tokenProp)
                        .header("Content-Type", "application/json; charset=utf-8")
                        .PUT(HttpRequest.BodyPublishers.ofString(GSON.toJson(new PerfilEmisorRequest(
                                "Emisor Reportes S.A.", "J0310000054321", "Managua",
                                "2255-2222", "reportes@latch.ni", "Alta reportes")), StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, emisorRes.statusCode(), emisorRes.body());
        HttpResponse<String> logoRes = cliente.send(
                HttpRequest.newBuilder(URI.create(base + "/api/v1/adjuntos"))
                        .header("Authorization", "Bearer " + tokenProp)
                        .header("Content-Type", "application/octet-stream")
                        .header("X-Entidad", "EMISOR_LOGO")
                        .header("X-Nombre-Archivo", "logo.png")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(baos.toByteArray()))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(201, logoRes.statusCode(), logoRes.body());
    }

    @AfterAll
    static void cerrar() {
        if (cliente != null) cliente.close();
        if (servidor != null) servidor.close();
        if (factory != null && !factory.isClosed()) factory.close();
        SesionUsuario.cerrarSesion();
    }

    @Test
    void generaRenderizaExportaRecibosYReportesYAislaPorUsuario() throws Exception {
        String tokenProp = autenticar(nombrePropietario);
        String tokenAsis = autenticar(nombreAsistente);

        HttpResponse<String> genCat = postJson("/api/v1/reportes/generar", tokenProp,
                new GenerarReporteRequest("PROPIEDADES_UNIDADES", null, null, null, null,
                        null, null, null, null, null, null, null, null, null, null, null, null, null, null));
        assertEquals(201, genCat.statusCode(), genCat.body());
        DocumentoReporteResponse docCat = GSON.fromJson(genCat.body(), DocumentoReporteResponse.class);
        assertTrue(docCat.admiteXlsx());
        assertTrue(docCat.totalPaginas() >= 1);

        HttpResponse<byte[]> pngRes = getBytes(
                "/api/v1/reportes/documentos/" + docCat.documentoId() + "/paginas/0?escala=1.5", tokenProp);
        assertEquals(200, pngRes.statusCode());
        assertEquals("image/png", pngRes.headers().firstValue("Content-Type").orElse(""));
        assertTrue(pngRes.body().length > 8);
        assertEquals((byte) 0x89, pngRes.body()[0]);
        assertEquals((byte) 'P', pngRes.body()[1]);
        assertEquals((byte) 'N', pngRes.body()[2]);
        assertEquals((byte) 'G', pngRes.body()[3]);

        HttpResponse<byte[]> pdfRes = getBytes(
                "/api/v1/reportes/documentos/" + docCat.documentoId() + "/pdf", tokenProp);
        assertEquals(200, pdfRes.statusCode());
        assertEquals("application/pdf", pdfRes.headers().firstValue("Content-Type").orElse(""));
        assertTrue(new String(pdfRes.body(), 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"));

        HttpResponse<byte[]> xlsxRes = getBytes(
                "/api/v1/reportes/documentos/" + docCat.documentoId() + "/xlsx", tokenProp);
        assertEquals(200, xlsxRes.statusCode());
        assertEquals((byte) 'P', xlsxRes.body()[0]);
        assertEquals((byte) 'K', xlsxRes.body()[1]);

        assertEquals(404, getBytes(
                "/api/v1/reportes/documentos/" + docCat.documentoId() + "/pdf", tokenAsis).statusCode());

        assertEquals(204, delete("/api/v1/reportes/documentos/" + docCat.documentoId(), tokenProp).statusCode());
        assertEquals(404, getBytes(
                "/api/v1/reportes/documentos/" + docCat.documentoId() + "/pdf", tokenProp).statusCode());

        HttpResponse<String> genEc = postJson("/api/v1/reportes/generar", tokenProp,
                new GenerarReporteRequest("ESTADO_CUENTA", LocalDate.now().toString(), null, null, null,
                        null, null, contratoId, null, null, null, null, null, null, null, null, null, null, null));
        assertEquals(201, genEc.statusCode(), genEc.body());

        HttpResponse<String> genRec = postJson("/api/v1/reportes/generar", tokenProp,
                new GenerarReporteRequest("RECIBO", null, null, null, null,
                        null, null, null, null, null, numeroReciboSembrado, null, null, null, null, null, null, null, null));
        assertEquals(201, genRec.statusCode(), genRec.body());
        DocumentoReporteResponse docRec = GSON.fromJson(genRec.body(), DocumentoReporteResponse.class);
        assertFalse(docRec.admiteXlsx());
        assertEquals(422, getBytes("/api/v1/reportes/documentos/" + docRec.documentoId() + "/xlsx", tokenProp).statusCode());

        HttpResponse<String> busqRes = get("/api/v1/recibos/buscar?numero=" + numeroReciboSembrado, tokenAsis);
        assertEquals(200, busqRes.statusCode());
        List<ReciboBusquedaItemResponse> recibos = GSON.fromJson(busqRes.body(),
                new TypeToken<List<ReciboBusquedaItemResponse>>() { }.getType());
        assertEquals(1, recibos.size());
        assertEquals(numeroReciboSembrado, recibos.getFirst().numeroRecibo());
    }

    @Test
    void creaVerificaYRestauraRespaldoYExigeModoMantenimiento() throws Exception {
        String tokenProp = autenticar(nombrePropietario);
        String tokenAsis = autenticar(nombreAsistente);

        assertEquals(403, get("/api/v1/admin/respaldos/estado", tokenAsis).statusCode());

        HttpResponse<String> estadoRes = get("/api/v1/admin/respaldos/estado", tokenProp);
        assertEquals(200, estadoRes.statusCode());
        assertNotNull(GSON.fromJson(estadoRes.body(), EstadoRespaldoResponse.class).mensaje());

        Path dirRespaldos = tempDir.resolve("respaldos-api");
        Files.createDirectories(dirRespaldos);

        HttpResponse<String> crearRes = postJson("/api/v1/admin/respaldos", tokenProp,
                new CrearRespaldoRequest(dirRespaldos.toString(), new String(CLAVE_RESPALDO)));
        assertEquals(201, crearRes.statusCode(), crearRes.body());
        ResultadoRespaldoResponse creado = GSON.fromJson(crearRes.body(), ResultadoRespaldoResponse.class);
        assertTrue(Files.isRegularFile(Path.of(creado.archivo())));
        assertEquals(1, creado.cantidadAdjuntos());

        HttpResponse<String> verRes = postJson("/api/v1/admin/respaldos/verificar", tokenProp,
                new VerificarRespaldoRequest(creado.archivo(), new String(CLAVE_RESPALDO)));
        assertEquals(200, verRes.statusCode(), verRes.body());
        ResultadoVerificacionRespaldoResponse verificado = GSON.fromJson(
                verRes.body(), ResultadoVerificacionRespaldoResponse.class);
        assertEquals("V16", verificado.esquemaVersion());
        assertEquals(1, verificado.adjuntosVerificados());

        Path dirAdjDestino = tempDir.resolve("adjuntos-restaurados-api");
        HttpResponse<String> sinMant = postJson("/api/v1/admin/respaldos/restaurar", tokenProp,
                new RestaurarRespaldoRequest(creado.archivo(), new String(CLAVE_RESPALDO),
                        urlAislada, "sa", "", dirAdjDestino.toString(), false));
        assertEquals(422, sinMant.statusCode());
        assertEquals(RestauracionException.CODIGO_CONCILIACION,
                GSON.fromJson(sinMant.body(), ErrorApi.Cuerpo.class).error().codigo());

        HttpResponse<String> conMant = postJson("/api/v1/admin/respaldos/restaurar", tokenProp,
                new RestaurarRespaldoRequest(creado.archivo(), new String(CLAVE_RESPALDO),
                        urlAislada, "sa", "", dirAdjDestino.toString(), true));
        assertEquals(200, conMant.statusCode(), conMant.body());
        ResultadoRestauracionResponse restaurado = GSON.fromJson(conMant.body(), ResultadoRestauracionResponse.class);
        assertEquals(1, restaurado.adjuntosVerificados());
        assertEquals(0, restaurado.hashesDiscordantes());
        assertTrue(Files.isDirectory(Path.of(restaurado.directorioAdjuntosRestaurado())));
    }

    @Test
    void centroReportesCubreLos19DocumentosPorRolConTotalesSeparadosYVacioLimpio() throws Exception {
        String tokenProp = autenticar(nombrePropietario);
        String tokenAsis = autenticar(nombreAsistente);
        LocalDate hoy = LocalDate.now();
        long reciboAnuladoNum = numeroReciboSembrado + 500L;

        new HibernateTransactions(factory).ejecutar(session -> {
            Usuario prop = session.createQuery("from Usuario u where u.nombre = :u", Usuario.class)
                    .setParameter("u", nombrePropietario)
                    .uniqueResult();
            UUID cUuid = UUID.fromString(contratoId);

            Cargo cargoVencido = new Cargo();
            cargoVencido.setContratoId(cUuid);
            cargoVencido.setTipo("Mora");
            cargoVencido.setPeriodo(hoy.minusMonths(1).withDayOfMonth(1));
            cargoVencido.setFechaEmision(hoy.minusDays(25));
            cargoVencido.setVenceEl(hoy.minusDays(15));
            cargoVencido.setImporte(new BigDecimal("45.00"));
            cargoVencido.setConcepto("Mora sintética");
            cargoVencido.setEstado("Pendiente");
            session.persist(cargoVencido);

            TipoCambio tasaAutorizada = TipoCambio.autorizada(hoy.minusDays(2),
                    new BigDecimal("36.62430000"), "BCN-Centro", Instant.now(), prop, "Prueba Centro");
            session.persist(tasaAutorizada);

            Pago pagoAnulado = new Pago();
            pagoAnulado.setContratoId(cUuid);
            pagoAnulado.setFechaPago(hoy);
            pagoAnulado.setMonedaOriginal("NIO");
            pagoAnulado.setMontoOriginal(new BigDecimal("3662.43"));
            pagoAnulado.setMetodo("Efectivo");
            pagoAnulado.setReferencia("REF-ANUL-CENTRO");
            pagoAnulado.anular("Prueba anulación", prop.getId(), Instant.now());
            pagoAnulado.aplicarConversion("USD", new BigDecimal("100.00"), tasaAutorizada);
            session.persist(pagoAnulado);
            session.flush();
            session.persist(new Recibo(reciboAnuladoNum, pagoAnulado, "Lucía Fernández — L-202"));

            var contrato = session.find(ni.edu.uam.proyectofinalprogramacionappescritorio.modelo.Contrato.class, cUuid);
            Unidad unidad = session.find(Unidad.class, contrato.getUnidadId());
            SolicitudMantenimiento sol = new SolicitudMantenimiento(
                    unidad.getId(), "Revisión eléctrica", "Media", "Técnico Centro", hoy, Instant.now(), prop);
            session.persist(sol);
            session.flush();
            session.persist(new GastoPropiedad(unidad.getPropiedadId(), sol.getId(),
                    hoy, new BigDecimal("120.00"), "USD", "Material eléctrico", Instant.now(), prop));
            return null;
        });

        List<String> tiposTabulares = List.of(
                "ESTADO_CUENTA", "DASHBOARD_RESUMEN", "CARTERA_VENCIDA", "CARGOS_CARTERA",
                "PAGOS_TABLA", "HISTORIAL_PAGOS", "INGRESOS_GASTOS", "GARANTIAS_DEPOSITOS",
                "LIQUIDACION_GARANTIAS", "PROPIEDADES_UNIDADES", "UNIDADES_CATALOGO", "OCUPACION",
                "INQUILINOS_CATALOGO", "CONTRATOS_OCUPACION", "CONTRATOS_POR_VENCER",
                "MANTENIMIENTO", "TASAS_CATALOGO", "TASAS_UTILIZADAS"
        );

        for (String tipo : tiposTabulares) {
            GenerarReporteRequest req = new GenerarReporteRequest(
                    tipo,
                    hoy.toString(),
                    hoy.minusMonths(2).toString(),
                    hoy.toString(),
                    60,
                    null, null,
                    "ESTADO_CUENTA".equals(tipo) ? contratoId : null,
                    null, null, null, null, null, null, null, null, null, null, null);

            assertEquals(401, postJson("/api/v1/reportes/generar", null, req).statusCode(),
                    "Sin autenticación debe rechazar " + tipo);

            HttpResponse<String> gen = postJson("/api/v1/reportes/generar", tokenAsis, req);
            assertEquals(201, gen.statusCode(), tipo + " -> " + gen.body());
            DocumentoReporteResponse doc = GSON.fromJson(gen.body(), DocumentoReporteResponse.class);
            assertTrue(doc.admiteXlsx(), tipo + " debe admitir XLSX");
            assertTrue(doc.totalPaginas() >= 1, tipo + " debe tener páginas");

            HttpResponse<byte[]> pdf = getBytes("/api/v1/reportes/documentos/" + doc.documentoId() + "/pdf", tokenAsis);
            assertEquals(200, pdf.statusCode(), tipo);
            assertTrue(new String(pdf.body(), 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"), tipo);

            HttpResponse<byte[]> xlsx = getBytes("/api/v1/reportes/documentos/" + doc.documentoId() + "/xlsx", tokenAsis);
            assertEquals(200, xlsx.statusCode(), tipo);
            assertEquals((byte) 'P', xlsx.body()[0], tipo);
            assertEquals((byte) 'K', xlsx.body()[1], tipo);

            if ("PAGOS_TABLA".equals(tipo)) {
                String hoja = leerHojaXlsx(xlsx.body());
                assertTrue(hoja.contains("REF-ANUL-CENTRO"), hoja);
                assertTrue(hoja.contains("<v>500.00</v>"), hoja);
                assertFalse(hoja.contains("<v>600.00</v>"), "El pago anulado no debe sumarse al neto: " + hoja);
            }

            assertEquals(204, delete("/api/v1/reportes/documentos/" + doc.documentoId(), tokenAsis).statusCode());
        }

        // Recibo anulado: solo PDF y marca anulado en búsqueda
        HttpResponse<String> genRecAnulado = postJson("/api/v1/reportes/generar", tokenProp,
                new GenerarReporteRequest("RECIBO", null, null, null, null, null, null, null, null,
                        null, reciboAnuladoNum, null, null, null, null, null, null, null, null));
        assertEquals(201, genRecAnulado.statusCode(), genRecAnulado.body());
        DocumentoReporteResponse docRec = GSON.fromJson(genRecAnulado.body(), DocumentoReporteResponse.class);
        assertFalse(docRec.admiteXlsx());
        assertEquals(422, getBytes("/api/v1/reportes/documentos/" + docRec.documentoId() + "/xlsx", tokenProp).statusCode());
        assertEquals(200, getBytes("/api/v1/reportes/documentos/" + docRec.documentoId() + "/pdf", tokenProp).statusCode());
        assertEquals(204, delete("/api/v1/reportes/documentos/" + docRec.documentoId(), tokenProp).statusCode());

        // Búsqueda de recibos por #numero y por referencia
        HttpResponse<String> busqHash = get("/api/v1/recibos/buscar?texto=%23" + reciboAnuladoNum, tokenAsis);
        assertEquals(200, busqHash.statusCode(), busqHash.body());
        List<ReciboBusquedaItemResponse> encontradosHash = GSON.fromJson(busqHash.body(),
                new TypeToken<List<ReciboBusquedaItemResponse>>() { }.getType());
        assertEquals(1, encontradosHash.size());
        assertEquals(reciboAnuladoNum, encontradosHash.getFirst().numeroRecibo());
        assertTrue(encontradosHash.getFirst().anulado());

        HttpResponse<String> busqRef = get("/api/v1/recibos/buscar?texto=REF-991", tokenProp);
        assertEquals(200, busqRef.statusCode());
        List<ReciboBusquedaItemResponse> encontradosRef = GSON.fromJson(busqRef.body(),
                new TypeToken<List<ReciboBusquedaItemResponse>>() { }.getType());
        assertFalse(encontradosRef.isEmpty());
        assertFalse(encontradosRef.getFirst().anulado());

        // Resultados vacíos con mensaje limpio (sin referencias a "tabla" ni "vista")
        for (String tipoFiltro : List.of("PAGOS_TABLA", "CARGOS_CARTERA", "UNIDADES_CATALOGO", "INQUILINOS_CATALOGO")) {
            HttpResponse<String> vacio = postJson("/api/v1/reportes/generar", tokenProp,
                    new GenerarReporteRequest(tipoFiltro, null, null, null, null,
                            null, null, null, null, null, null, null, null, null, null, null, null,
                            "__INEXISTENTE_999__", null));
            assertEquals(422, vacio.statusCode(), tipoFiltro + " -> " + vacio.body());
            String msg = GSON.fromJson(vacio.body(), ErrorApi.Cuerpo.class).error().mensaje();
            assertFalse(msg.toLowerCase().contains("en la tabla"), msg);
            assertFalse(msg.toLowerCase().contains("en la vista"), msg);
        }

        // Rango de fechas inválido en TASAS_CATALOGO -> 422
        HttpResponse<String> rangoInvalido = postJson("/api/v1/reportes/generar", tokenProp,
                new GenerarReporteRequest("TASAS_CATALOGO", null, hoy.toString(), hoy.minusDays(5).toString(),
                        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null));
        assertEquals(422, rangoInvalido.statusCode(), rangoInvalido.body());

        // Informe vacío por corte/rango sigue generando PDF/XLSX válidos
        HttpResponse<String> ingresosFuturo = postJson("/api/v1/reportes/generar", tokenProp,
                new GenerarReporteRequest("INGRESOS_GASTOS", null, hoy.plusYears(5).toString(),
                        hoy.plusYears(5).plusDays(5).toString(), null, null, null, null, null,
                        null, null, null, null, null, null, null, null, null, null));
        assertEquals(201, ingresosFuturo.statusCode(), ingresosFuturo.body());
        DocumentoReporteResponse docVacio = GSON.fromJson(ingresosFuturo.body(), DocumentoReporteResponse.class);
        assertEquals(204, delete("/api/v1/reportes/documentos/" + docVacio.documentoId(), tokenProp).statusCode());
    }

    private static String leerHojaXlsx(byte[] xlsx) throws Exception {
        Map<String, String> entradas = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(xlsx), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                zis.transferTo(buf);
                entradas.put(entry.getName(), buf.toString(StandardCharsets.UTF_8));
                zis.closeEntry();
            }
        }
        String hoja = entradas.get("xl/worksheets/sheet1.xml");
        assertNotNull(hoja, "Falta sheet1.xml en XLSX");
        return hoja;
    }

    private static PropiedadResponse crearProp(String token) throws Exception {
        HttpResponse<String> res = postJson("/api/v1/propiedades", token,
                new PropiedadRequest("Edificio Central", "Carretera Sur", true,
                        "Carlos Mendoza", "carlos@latch.ni", "2222-3333", null));
        assertEquals(201, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), PropiedadResponse.class);
    }

    private static UnidadResponse crearUnidad(String token, String propiedadId) throws Exception {
        HttpResponse<String> res = postJson("/api/v1/unidades", token,
                new UnidadRequest(propiedadId, "L-202", "Local 202", "Local comercial",
                        "Disponible", "500.00", "USD", null));
        assertEquals(201, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), UnidadResponse.class);
    }

    private static InquilinoResponse crearInquilino(String token) throws Exception {
        HttpResponse<String> res = postJson("/api/v1/inquilinos", token,
                new InquilinoRequest("Lucía Fernández", "001-120290-0002B",
                        "8888-1111", "lucia@latch.ni", "Contacto Ref", true, null));
        assertEquals(201, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), InquilinoResponse.class);
    }

    private static ContratoResponse crearContrato(String token, String unidadId, String inquilinoId, LocalDate hoy)
            throws Exception {
        HttpResponse<String> res = postJson("/api/v1/contratos", token,
                new ContratoRequest(unidadId, inquilinoId, hoy.minusMonths(1).toString(),
                        hoy.plusMonths(11).toString(), "500.00", "USD", 5, "500.00", "Vigente", null));
        assertEquals(201, res.statusCode(), res.body());
        return GSON.fromJson(res.body(), ContratoResponse.class);
    }

    private static String autenticar(String usuario) throws Exception {
        HttpResponse<String> res = postJson("/api/v1/auth/login", null, new LoginRequest(usuario, new String(PASSWORD)));
        assertEquals(200, res.statusCode(), res.body());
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
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(base + ruta))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(cuerpo), StandardCharsets.UTF_8));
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
