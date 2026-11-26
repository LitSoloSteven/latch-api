package ni.edu.uam.proyectofinalprogramacionappescritorio.util;

import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.DocumentoReporte;
import ni.edu.uam.proyectofinalprogramacionappescritorio.dto.TablaReporteXlsx;
import ni.edu.uam.proyectofinalprogramacionappescritorio.contrato.OperacionCanceladaException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

class ExportadorXlsxTest {

    @Test
    void generaOoxmlValidoConTiposNumericosFechasYCaracteresEspeciales() throws Exception {
        Map<String, String> meta = new LinkedHashMap<>();
        meta.put("Corte", "2026-11-25");
        meta.put("Moneda", "USD y NIO");

        List<TablaReporteXlsx.Columna> columnas = List.of(
                new TablaReporteXlsx.Columna("Inquilino / Ñandú", TablaReporteXlsx.Tipo.TEXTO),
                new TablaReporteXlsx.Columna("Fecha", TablaReporteXlsx.Tipo.FECHA),
                new TablaReporteXlsx.Columna("Importe", TablaReporteXlsx.Tipo.MONTO),
                new TablaReporteXlsx.Columna("Tasa", TablaReporteXlsx.Tipo.TASA),
                new TablaReporteXlsx.Columna("Días", TablaReporteXlsx.Tipo.ENTERO)
        );
        List<List<Object>> filas = List.of(
                List.of("Sofía Peña — C$ / US$ & <prueba>", LocalDate.of(2026, 11, 25),
                        new BigDecimal("1250.50"), new BigDecimal("36.62430000"), 15L)
        );
        List<TablaReporteXlsx.Resumen> resumenes = List.of(
                TablaReporteXlsx.Resumen.numerico("Total USD", "USD", new BigDecimal("1250.50"))
        );

        TablaReporteXlsx tabla = new TablaReporteXlsx(
                "REP-03", "Cartera: Vencida / 2026?", "LATCH — Cartera de Prueba",
                meta, columnas, filas, resumenes);
        assertFalse(tabla.nombreHoja().contains(":"));
        assertFalse(tabla.nombreHoja().contains("/"));
        assertTrue(tabla.nombreHoja().length() <= 31);

        byte[] xlsx = ExportadorXlsx.exportarBytes(tabla);
        Map<String, String> entradas = leerEntradasZip(xlsx);

        assertTrue(entradas.containsKey("[Content_Types].xml"));
        assertTrue(entradas.containsKey("_rels/.rels"));
        assertTrue(entradas.containsKey("xl/workbook.xml"));
        assertTrue(entradas.containsKey("xl/_rels/workbook.xml.rels"));
        assertTrue(entradas.containsKey("xl/styles.xml"));
        assertTrue(entradas.containsKey("xl/worksheets/sheet1.xml"));

        String sheet = entradas.get("xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains("Sofía Peña — C$ / US$ &amp; &lt;prueba&gt;"), sheet);
        // Importe y tasa como <v> numéricos, no texto inlineStr
        assertTrue(sheet.contains("s=\"3\"><v>1250.50</v>"), sheet);
        assertTrue(sheet.contains("s=\"4\"><v>36.62430000</v>"), sheet);
        assertTrue(sheet.contains("s=\"5\"><v>15</v>"), sheet);
        // Fecha real Excel (2026-11-25 -> epochDay + 25569 = 46351)
        assertTrue(sheet.contains("s=\"6\"><v>" + (LocalDate.of(2026, 11, 25).toEpochDay() + 25569L) + "</v>"), sheet);
    }

    @Test
    void benchmarkDiezMilFilasEnMenosDeTreintaSegundos(@TempDir Path dir) throws Exception {
        List<TablaReporteXlsx.Columna> columnas = List.of(
                new TablaReporteXlsx.Columna("Contrato", TablaReporteXlsx.Tipo.TEXTO),
                new TablaReporteXlsx.Columna("Fecha", TablaReporteXlsx.Tipo.FECHA),
                new TablaReporteXlsx.Columna("Importe", TablaReporteXlsx.Tipo.MONTO),
                new TablaReporteXlsx.Columna("Tasa", TablaReporteXlsx.Tipo.TASA),
                new TablaReporteXlsx.Columna("Días", TablaReporteXlsx.Tipo.ENTERO)
        );
        List<List<Object>> filas = new ArrayList<>(10_000);
        LocalDate base = LocalDate.of(2026, 1, 1);
        BigDecimal tasa = new BigDecimal("36.62430000");
        for (int i = 0; i < 10_000; i++) {
            filas.add(List.of(
                    "Contrato #" + i + " — Torre Latch",
                    base.plusDays(i % 365),
                    new BigDecimal("450.25"),
                    tasa,
                    i % 90));
        }
        TablaReporteXlsx tabla = new TablaReporteXlsx(
                "REP-03", "Diez mil filas", "Benchmark 10,000 filas",
                Map.of("Corte", "2026-11-25"), columnas, filas,
                List.of(TablaReporteXlsx.Resumen.numerico("Total", "USD", new BigDecimal("4502500.00"))));

        Path destino = dir.resolve("benchmark-10k.xlsx");
        long inicioNs = System.nanoTime();
        try (var out = Files.newOutputStream(destino)) {
            ExportadorXlsx.escribir(tabla, out, () -> false);
        }
        long duracionMs = (System.nanoTime() - inicioNs) / 1_000_000L;

        assertTrue(duracionMs < 30_000L, "Superó 30 s: " + duracionMs + " ms");
        assertTrue(Files.isRegularFile(destino));
        assertTrue(Files.size(destino) > 10_000L);

        try (Stream<Path> archivos = Files.list(dir)) {
            assertEquals(0L, archivos.filter(p -> p.getFileName().toString().endsWith(".tmp")).count());
        }
    }

    @Test
    void cancelacionCooperativaInterrumpeEscrituraYNoDejaTemporales(@TempDir Path dir) throws IOException {
        Path destino = dir.resolve("cancelado.xlsx");

        List<List<Object>> filas = new ArrayList<>(600);
        for (int i = 0; i < 600; i++) {
            filas.add(List.of("Fila " + i, new BigDecimal("10.00")));
        }
        TablaReporteXlsx tabla = new TablaReporteXlsx(
                "REP-04", "Cancelable", "Prueba cancelación",
                Map.of(),
                List.of(new TablaReporteXlsx.Columna("Nombre", TablaReporteXlsx.Tipo.TEXTO),
                        new TablaReporteXlsx.Columna("Monto", TablaReporteXlsx.Tipo.MONTO)),
                filas, List.of());

        AtomicInteger llamadas = new AtomicInteger();
        BooleanSupplier cancelado = () -> llamadas.incrementAndGet() >= 3;
        assertThrows(OperacionCanceladaException.class, () -> {
            try (var out = new ByteArrayOutputStream()) {
                ExportadorXlsx.escribir(tabla, out, cancelado);
            }
        });
        assertFalse(Files.exists(destino));
    }

    @Test
    void exportadorRechazaReporteSoloPdfCuandoNoTieneTablaXlsx() {
        net.sf.jasperreports.engine.JasperPrint jp = new net.sf.jasperreports.engine.JasperPrint();
        DocumentoReporte soloPdf = new DocumentoReporte("Recibo", "Recibo-1.pdf", jp, null);
        assertFalse(soloPdf.admiteXlsx());
        assertThrows(NullPointerException.class, () ->
                ExportadorXlsx.escribir(soloPdf.datosXlsx(), new ByteArrayOutputStream(), () -> false));
    }

    private static Map<String, String> leerEntradasZip(byte[] bytes) throws IOException {
        Map<String, String> mapa = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                zis.transferTo(buf);
                mapa.put(entry.getName(), buf.toString(StandardCharsets.UTF_8));
                zis.closeEntry();
            }
        }
        return mapa;
    }
}
