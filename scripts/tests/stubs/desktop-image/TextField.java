import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** A real window with one text field at its top, which writes the field's text to a file at every change. */
public class TextField {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            var field = new JTextField();
            field.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
            field.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent event) { write(); }
                public void removeUpdate(DocumentEvent event) { write(); }
                public void changedUpdate(DocumentEvent event) { write(); }
                private void write() {
                    try {
                        Files.writeString(Path.of(args[0]), field.getText());
                    } catch (Exception failure) {
                        throw new RuntimeException(failure);
                    }
                }
            });
            var colours = new JPanel() {
                @Override protected void paintComponent(Graphics graphics) {
                    ((Graphics2D) graphics).setPaint(new GradientPaint(0, 0, java.awt.Color.RED, getWidth(), 0, java.awt.Color.BLUE));
                    graphics.fillRect(0, 0, getWidth(), getHeight());
                }
            };
            var frame = new JFrame();
            frame.add(field, java.awt.BorderLayout.NORTH);
            frame.add(colours);
            frame.setBounds(0, 0, 1200, 400);
            frame.setVisible(true);
        });
    }
}
