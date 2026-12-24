/*
 * Decompiled with CFR 0.152.
 */
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JLabel;
import javax.swing.border.EmptyBorder;

class Pill
extends JLabel {
    Color col;

    Pill(String string, Color color) {
        super(string);
        this.col = color;
        this.setFont(F.of(1, 12));
        this.setForeground(color);
        this.setBorder(new EmptyBorder(3, 10, 3, 10));
        this.setOpaque(false);
    }

    void set(String string, Color color) {
        this.setText(string);
        this.col = color;
        this.setForeground(color);
        this.repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D graphics2D = (Graphics2D)graphics.create();
        graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics2D.setColor(new Color(this.col.getRed(), this.col.getGreen(), this.col.getBlue(), 44));
        graphics2D.fillRoundRect(0, 0, this.getWidth(), this.getHeight(), this.getHeight(), this.getHeight());
        graphics2D.dispose();
        super.paintComponent(graphics);
    }
}

