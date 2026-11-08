package com.eldodoron.Scme.client.border;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

public class HexTextureGeneratorTest {

    @Test
    public void generateHexShieldTexture() throws IOException {
        int width = 128;
        int height = 128;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // Fill fully transparent
        g.setBackground(new Color(0, 0, 0, 0));
        g.clearRect(0, 0, width, height);

        // Honeycomb parameters
        // To tile seamlessly on 128x128:
        // 4 columns, 4 rows of hexagonal cells
        float colWidth = 32.0f;
        float rowHeight = 32.0f;

        // Draw hexagon edges across repeating grid (including wrap-around margins -1 to 5)
        for (int col = -1; col <= 5; col++) {
            for (int row = -1; row <= 5; row++) {
                float cx = col * colWidth + (row % 2 == 1 ? colWidth / 2.0f : 0.0f);
                float cy = row * (rowHeight * 0.75f);

                float radius = 18.0f;
                int[] xPoints = new int[6];
                int[] yPoints = new int[6];
                for (int i = 0; i < 6; i++) {
                    double angle = Math.PI / 6.0 + i * Math.PI / 3.0;
                    xPoints[i] = Math.round((float) (cx + radius * Math.cos(angle)));
                    yPoints[i] = Math.round((float) (cy + radius * Math.sin(angle)));
                }

                // Inner faint glow
                g.setColor(new Color(255, 255, 255, 18));
                g.fillPolygon(xPoints, yPoints, 6);

                // Outer soft bloom
                g.setColor(new Color(255, 255, 255, 70));
                g.setStroke(new BasicStroke(4.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawPolygon(xPoints, yPoints, 6);

                // Sharp core line
                g.setColor(new Color(255, 255, 255, 240));
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawPolygon(xPoints, yPoints, 6);
            }
        }
        g.dispose();

        File outDir = new File("src/main/resources/assets/scme/textures/environment");
        outDir.mkdirs();
        File outFile = new File(outDir, "hex_shield.png");
        ImageIO.write(image, "PNG", outFile);
        org.junit.jupiter.api.Assertions.assertTrue(outFile.exists());

        // Generate ground_line.png
        BufferedImage lineImg = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D lg = lineImg.createGraphics();
        lg.setBackground(new Color(0, 0, 0, 0));
        lg.clearRect(0, 0, 64, 64);
        for (int y = 0; y < 64; y++) {
            float dist = Math.abs(y - 31.5f) / 32.0f;
            int alpha = (int) (Math.pow(1.0f - dist, 2.5) * 255.0f);
            alpha = Math.max(0, Math.min(255, alpha));
            lg.setColor(new Color(255, 255, 255, alpha));
            lg.drawLine(0, y, 64, y);
        }
        lg.dispose();
        File lineFile = new File(outDir, "ground_line.png");
        ImageIO.write(lineImg, "PNG", lineFile);
        org.junit.jupiter.api.Assertions.assertTrue(lineFile.exists());
    }
}
