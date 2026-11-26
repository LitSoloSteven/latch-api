package ni.edu.uam.proyectofinalprogramacionappescritorio.util;

import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperPrintManager;
import ni.edu.uam.proyectofinalprogramacionappescritorio.contrato.ConstantesLatch;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;

/** Renderiza páginas de JasperPrint a PNG sobre lienzo blanco en el servidor (sin JavaFX). */
public final class RenderizadorVistaPreviaReporte {

    public static final float ZOOM_MIN = ConstantesLatch.ZOOM_MIN;
    public static final float ZOOM_MAX = ConstantesLatch.ZOOM_MAX;
    public static final float ZOOM_PASO = ConstantesLatch.ZOOM_PASO;
    public static final float ZOOM_INICIAL = ConstantesLatch.ZOOM_INICIAL;

    private RenderizadorVistaPreviaReporte() { }

    public static int totalPaginas(JasperPrint jasperPrint) {
        if (jasperPrint == null || jasperPrint.getPages() == null) {
            return 0;
        }
        return jasperPrint.getPages().size();
    }

    public static float acotarZoom(float escala) {
        return ConstantesLatch.acotarZoom(escala);
    }

    public static BufferedImage renderizarPaginaAwt(JasperPrint jasperPrint, int indicePagina, float escala) {
        Objects.requireNonNull(jasperPrint, "Falta el documento de reporte.");
        int total = totalPaginas(jasperPrint);
        if (total == 0) {
            throw new IllegalArgumentException("El reporte no contiene páginas para previsualizar.");
        }
        if (indicePagina < 0 || indicePagina >= total) {
            throw new IndexOutOfBoundsException("Índice de página fuera de rango: " + indicePagina);
        }

        float escalaAcotada = acotarZoom(escala);
        Image imagenRenderizada;
        try {
            imagenRenderizada = JasperPrintManager.printPageToImage(jasperPrint, indicePagina, escalaAcotada);
        } catch (JRException error) {
            throw new IllegalStateException("No se pudo renderizar la página del reporte.", error);
        }
        if (imagenRenderizada == null) {
            throw new IllegalStateException("JasperReports devolvió una imagen nula para la página.");
        }

        int ancho = Math.max(1, imagenRenderizada.getWidth(null));
        int alto = Math.max(1, imagenRenderizada.getHeight(null));

        BufferedImage lienzo = new BufferedImage(ancho, alto, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = lienzo.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, ancho, alto);
            g.drawImage(imagenRenderizada, 0, 0, null);
        } finally {
            g.dispose();
        }
        return lienzo;
    }

    public static byte[] renderizarPaginaPng(JasperPrint jasperPrint, int indicePagina, float escala) {
        BufferedImage imagen = renderizarPaginaAwt(jasperPrint, indicePagina, escala);
        try (ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            if (!ImageIO.write(imagen, "png", salida)) {
                throw new IllegalStateException("No hay codificador PNG disponible.");
            }
            return salida.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("No se pudo codificar la página del reporte a PNG.", error);
        }
    }
}
