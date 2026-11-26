package ni.edu.uam.proyectofinalprogramacionappescritorio.util;

import net.sf.jasperreports.engine.JRPrintPage;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.base.JRBasePrintPage;
import net.sf.jasperreports.engine.data.JRBeanCollectionDataSource;
import ni.edu.uam.proyectofinalprogramacionappescritorio.service.ReporteService;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pruebas de renderizado AWT/PNG de reportes JasperReports en el servidor API sin JavaFX. */
class RenderizadorVistaPreviaReporteTest {

    @Test
    void renderizaPaginaRealConFondoBlancoYDimensionesPositivas() throws Exception {
        JasperPrint jasperPrint = generarJasperPrintUnidades();

        assertEquals(1, RenderizadorVistaPreviaReporte.totalPaginas(jasperPrint));
        assertEquals(0.50f, RenderizadorVistaPreviaReporte.acotarZoom(0.10f));
        assertEquals(2.00f, RenderizadorVistaPreviaReporte.acotarZoom(5.00f));
        assertEquals(1.00f, RenderizadorVistaPreviaReporte.acotarZoom(Float.NaN));

        BufferedImage imagen = RenderizadorVistaPreviaReporte.renderizarPaginaAwt(jasperPrint, 0, 1.00f);
        int ancho = imagen.getWidth();
        int alto = imagen.getHeight();
        assertTrue(ancho > 100 && alto > 100, "Dimensiones inválidas: " + ancho + "x" + alto);
        assertEquals(0xFFFFFFFF, imagen.getRGB(0, 0), "La esquina debe tener fondo blanco opaco");

        boolean hayContenidoNoBlanco = false;
        for (int y = 0; y < alto && !hayContenidoNoBlanco; y += 4) {
            for (int x = 0; x < ancho; x += 4) {
                if (imagen.getRGB(x, y) != 0xFFFFFFFF) {
                    hayContenidoNoBlanco = true;
                    break;
                }
            }
        }
        assertTrue(hayContenidoNoBlanco, "La página renderizada debe contener trazos visibles del reporte");

        byte[] png = RenderizadorVistaPreviaReporte.renderizarPaginaPng(jasperPrint, 0, 1.00f);
        BufferedImage decodificada = ImageIO.read(new ByteArrayInputStream(png));
        assertNotNull(decodificada);
        assertEquals(ancho, decodificada.getWidth());
        assertEquals(alto, decodificada.getHeight());
    }

    @Test
    void manejaDocumentoSinPaginasYIndiceFueraDeRango() {
        JasperPrint vacio = new JasperPrint();
        assertEquals(0, RenderizadorVistaPreviaReporte.totalPaginas(vacio));
        assertThrows(IllegalArgumentException.class,
                () -> RenderizadorVistaPreviaReporte.renderizarPaginaPng(vacio, 0, 1.00f));

        JasperPrint unaPagina = new JasperPrint();
        JRPrintPage pagina = new JRBasePrintPage();
        unaPagina.addPage(pagina);
        unaPagina.setPageWidth(595);
        unaPagina.setPageHeight(842);

        assertThrows(IndexOutOfBoundsException.class,
                () -> RenderizadorVistaPreviaReporte.renderizarPaginaPng(unaPagina, -1, 1.00f));
        assertThrows(IndexOutOfBoundsException.class,
                () -> RenderizadorVistaPreviaReporte.renderizarPaginaPng(unaPagina, 1, 1.00f));
    }

    private static JasperPrint generarJasperPrintUnidades() throws Exception {
        try (InputStream plantilla = RenderizadorVistaPreviaReporteTest.class
                .getResourceAsStream("/reportes/unidades.jrxml")) {
            assertNotNull(plantilla);
            JasperReport report = JasperCompileManager.compileReport(plantilla);
            Map<String, Object> params = new HashMap<>();
            params.put("TITULO_SISTEMA", "LATCH — Catálogo de Unidades");
            params.put("GENERADO_POR", "Prueba");
            params.put("TOTAL_UNIDADES", 1);
            params.put("UNIDADES_DISPONIBLES", 1);
            params.put("UNIDADES_OCUPADAS", 0);
            params.put("TOTAL_CANON_USD", "450.00");
            params.put("TOTAL_CANON_NIO", "0.00");

            var fila = new ReporteService.FilaUnidadReporte(
                    "Torre Norte", "U-01", "Apartamento", "Disponible",
                    new BigDecimal("450.00"), "USD", "Unidad de prueba");
            return JasperFillManager.fillReport(report, params, new JRBeanCollectionDataSource(List.of(fila)));
        }
    }
}
