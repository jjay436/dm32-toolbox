/*
 * Decompiled with CFR 0.152.
 */
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.JPanel;

class RoundPanel
extends JPanel {
    Color bg;
    int r;

    RoundPanel(Color color, int n) {
        this.bg = Theme.tint(color);
        this.r = n;
        this.setOpaque(false);
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D graphics2D = (Graphics2D)graphics.create();
        graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics2D.setColor(this.bg);
        graphics2D.fill(new RoundRectangle2D.Float(0.0f, 0.0f, this.getWidth(), this.getHeight(), this.r, this.r));
        if (Theme.material != 0 && this.bg.getAlpha() < 255) {
            graphics2D.setColor(new java.awt.Color(255, 255, 255, Theme.isDark() ? 30 : 130));
            graphics2D.setStroke(new java.awt.BasicStroke(1.0f));
            graphics2D.draw(new RoundRectangle2D.Float(0.5f, 0.5f, this.getWidth() - 1, this.getHeight() - 1, this.r, this.r));
        }
        graphics2D.dispose();
        super.paintComponent(graphics);
    }
}

