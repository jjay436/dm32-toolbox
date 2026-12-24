/*
 * Decompiled with CFR 0.152.
 */
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import javax.swing.JButton;
import javax.swing.border.EmptyBorder;

class Btn
extends JButton {
    Color bg;
    Color fg;
    boolean outline;

    Btn(String string, Color color, Color color2, boolean bl) {
        super(string);
        this.bg = color;
        this.fg = color2;
        this.outline = bl;
        this.setFont(F.of(1, 13));
        this.setForeground(color2);
        this.setContentAreaFilled(false);
        this.setBorder(new EmptyBorder(bl ? 8 : 9, 16, bl ? 8 : 9, 16));
        this.setFocusPainted(false);
        this.setCursor(new Cursor(12));
    }

    java.awt.Dimension fit(java.awt.Dimension d) {
        if (d == null || d.height < 32) {
            return d;
        }
        String s = this.getText();
        if (s == null) {
            return d;
        }
        int need = this.getFontMetrics(this.getFont()).stringWidth(s.replaceAll("<[^>]+>", "")) + 40;
        return need > d.width ? new java.awt.Dimension(need, d.height) : d;
    }

    @Override
    public void setPreferredSize(java.awt.Dimension d) {
        super.setPreferredSize(this.fit(d));
    }

    @Override
    public void setMaximumSize(java.awt.Dimension d) {
        super.setMaximumSize(this.fit(d));
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D graphics2D = (Graphics2D)graphics.create();
        graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int n = Math.min(12, Math.max(6, Theme.r()));
        if (this.outline) {
            graphics2D.setColor(Theme.sep());
            graphics2D.setStroke(new BasicStroke(1.0f));
            graphics2D.draw(new RoundRectangle2D.Float(0.5f, 0.5f, this.getWidth() - 1, this.getHeight() - 1, n, n));
            if (this.getModel().isRollover()) {
                graphics2D.setColor(new Color(255, 255, 255, 14));
                graphics2D.fill(new RoundRectangle2D.Float(0.0f, 0.0f, this.getWidth(), this.getHeight(), n, n));
            }
        } else {
            graphics2D.setColor(this.isEnabled() ? (this.getModel().isRollover() ? this.bg.brighter() : this.bg) : Theme.inner());
            graphics2D.fillRoundRect(0, 0, this.getWidth(), this.getHeight(), n, n);
        }
        graphics2D.dispose();
        super.paintComponent(graphics);
    }
}

