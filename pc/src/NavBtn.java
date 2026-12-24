/*
 * Decompiled with CFR 0.152.
 */
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.JButton;
import javax.swing.border.EmptyBorder;

class NavBtn
extends JButton {
    boolean on;

    NavBtn(String string) {
        super(string);
        this.setFont(F.of(0, 14));
        this.setHorizontalAlignment(2);
        this.setBorder(new EmptyBorder(9, 12, 9, 12));
        this.setContentAreaFilled(false);
        this.setFocusPainted(false);
        this.setCursor(new Cursor(12));
        this.setForeground(Theme.sub());
        this.addMouseListener(new MouseAdapter(){

            @Override
            public void mouseEntered(MouseEvent mouseEvent) {
                NavBtn.this.setForeground(Theme.txt());
                NavBtn.this.repaint();
            }

            @Override
            public void mouseExited(MouseEvent mouseEvent) {
                if (!NavBtn.this.on) {
                    NavBtn.this.setForeground(Theme.sub());
                }
                NavBtn.this.repaint();
            }
        });
    }

    void setOn(boolean bl) {
        this.on = bl;
        this.setForeground(bl ? (Theme.isDark() ? Theme.txt() : Theme.acc()) : Theme.sub());
        this.setFont(F.of(bl ? 1 : 0, 14));
        this.repaint();
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D graphics2D = (Graphics2D)graphics.create();
        graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (this.on) {
            graphics2D.setColor(Theme.alpha(Theme.acc(), Theme.isDark() ? 62 : 30));
            graphics2D.fillRoundRect(0, 0, this.getWidth(), this.getHeight(), Math.max(6, Theme.r() - 4), Math.max(6, Theme.r() - 4));
        } else if (this.getModel().isRollover()) {
            graphics2D.setColor(Theme.inner());
            graphics2D.fillRoundRect(0, 0, this.getWidth(), this.getHeight(), Math.max(6, Theme.r() - 4), Math.max(6, Theme.r() - 4));
        }
        graphics2D.dispose();
        super.paintComponent(graphics);
    }
}

