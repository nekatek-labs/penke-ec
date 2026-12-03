package com.nekateklabs.penke.mcp;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * Ventana propia de Penké para confirmar una firma pedida por una IA: muestra
 * qué se va a firmar, deja elegir el certificado y pide la contraseña. La
 * contraseña solo vive en esta ventana y en la memoria del proceso mientras se firma.
 */
public final class VentanaConfirmacion implements Confirmador {

    private static final Color ROJO = new Color(0xB91C1C);
    private static final String OTRO_ARCHIVO = "Otro archivo .p12 / .pfx…";

    @Override
    public Optional<Aprobacion> confirmar(Solicitud s, Abridor abridor) throws InterruptedException {
        if (GraphicsEnvironment.isHeadless()) {
            throw new IllegalStateException("No hay pantalla para mostrar la ventana de confirmación de Penké.");
        }
        CompletableFuture<Optional<Aprobacion>> resultado = new CompletableFuture<>();
        SwingUtilities.invokeLater(() -> new Dialogo(s, abridor, resultado).setVisible(true));
        try {
            return resultado.get();
        } catch (InterruptedException e) {
            // La IA canceló la petición: se cierra la ventana
            resultado.complete(Optional.empty());
            throw e;
        } catch (ExecutionException e) {
            throw new IllegalStateException("La ventana de confirmación falló: " + e.getCause().getMessage(), e);
        }
    }

    private static final class Dialogo extends JDialog {
        private final Abridor abridor;
        private final CompletableFuture<Optional<Aprobacion>> resultado;
        private final JComboBox<Object> certificado;
        private final JPasswordField clave = new JPasswordField(22);
        private final JLabel etiquetaClave = new JLabel("Contraseña del certificado");
        private final JCheckBox qr;
        private final JLabel mensaje = new JLabel(" ");
        private final JButton firmar = new JButton("Firmar");
        private final JButton cancelar = new JButton("Cancelar");

        Dialogo(Solicitud s, Abridor abridor, CompletableFuture<Optional<Aprobacion>> resultado) {
            super((java.awt.Frame) null, "Penké — Confirmar firma", true);
            this.abridor = abridor;
            this.resultado = resultado;
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}

            setAlwaysOnTop(true);
            setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
            addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent e) { terminar(Optional.empty()); }
            });
            resultado.whenComplete((r, e) -> SwingUtilities.invokeLater(this::dispose));

            JPanel cuerpo = new JPanel();
            cuerpo.setLayout(new BoxLayout(cuerpo, BoxLayout.Y_AXIS));
            cuerpo.setBorder(BorderFactory.createEmptyBorder(16, 18, 10, 18));

            JLabel titulo = new JLabel("Un asistente de IA pide firmar este documento");
            titulo.setFont(titulo.getFont().deriveFont(Font.BOLD, titulo.getFont().getSize2D() + 2f));
            agregar(cuerpo, titulo, 10);
            agregar(cuerpo, new JLabel("<html><b>" + escapar(s.documento()) + "</b><br><span style='color:#555'>"
                + escapar(s.carpeta()) + "</span></html>"), 10);

            StringBuilder lugares = new StringBuilder("<html>" + (s.lugares().size() == 1 ? "1 firma:" : s.lugares().size() + " firmas:"));
            for (String l : s.lugares()) lugares.append("<br>• ").append(escapar(l));
            if (!s.razon().isBlank()) lugares.append("<br>Razón: ").append(escapar(s.razon()));
            if (!s.localizacion().isBlank()) lugares.append("<br>Lugar: ").append(escapar(s.localizacion()));
            JLabel detalle = new JLabel(lugares.append("</html>").toString());
            agregar(cuerpo, detalle, 14);

            List<Object> opciones = new ArrayList<>(s.opciones());
            opciones.add(OTRO_ARCHIVO);
            certificado = new JComboBox<>(opciones.toArray());
            if (s.sugerida() != null) certificado.setSelectedItem(s.sugerida());
            certificado.addActionListener(e -> alCambiarCertificado());
            agregar(cuerpo, new JLabel("Certificado"), 4);
            agregar(cuerpo, certificado, 10);

            agregar(cuerpo, etiquetaClave, 4);
            agregar(cuerpo, clave, 10);

            qr = new JCheckBox("QR verificable en penke.nekateklabs.com (publica nombre y cédula)", s.qrVerificable());
            agregar(cuerpo, qr, 8);

            mensaje.setForeground(ROJO);
            agregar(cuerpo, mensaje, 4);

            JPanel botones = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            botones.add(cancelar);
            botones.add(firmar);
            cancelar.addActionListener(e -> terminar(Optional.empty()));
            firmar.addActionListener(e -> intentar());
            getRootPane().setDefaultButton(firmar);

            setLayout(new BorderLayout());
            add(cuerpo, BorderLayout.CENTER);
            add(botones, BorderLayout.SOUTH);
            alCambiarCertificado();
            pack();
            setMinimumSize(new Dimension(Math.max(getWidth(), 460), getHeight()));
            setLocationRelativeTo(null);
            if (s.opciones().isEmpty()) SwingUtilities.invokeLater(this::elegirArchivo);
        }

        private static void agregar(JPanel p, JComponent c, int separacion) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            if (c instanceof JComboBox<?> || c instanceof JPasswordField) {
                c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            }
            p.add(c);
            p.add(Box.createVerticalStrut(separacion));
        }

        private void alCambiarCertificado() {
            Object sel = certificado.getSelectedItem();
            if (OTRO_ARCHIVO.equals(sel)) {
                SwingUtilities.invokeLater(this::elegirArchivo);
                return;
            }
            boolean token = sel instanceof OpcionCert o && o.tipo() == OpcionCert.Tipo.TOKEN;
            etiquetaClave.setText(token ? "PIN del token (si lo dejas vacío, lo pide Windows)" : "Contraseña del certificado");
            mensaje.setText(" ");
            clave.requestFocusInWindow();
        }

        private void elegirArchivo() {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("Elige tu certificado de firma");
            fc.setFileFilter(new FileNameExtensionFilter("Certificado de firma (.p12, .pfx)", "p12", "pfx"));
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                String ruta = fc.getSelectedFile().getAbsolutePath();
                OpcionCert nuevo = OpcionCert.archivo(ruta, fc.getSelectedFile().getName());
                certificado.insertItemAt(nuevo, 0);
                certificado.setSelectedItem(nuevo);
            } else if (OTRO_ARCHIVO.equals(certificado.getSelectedItem()) && certificado.getItemCount() > 1) {
                certificado.setSelectedIndex(0);
            }
        }

        private void intentar() {
            if (!(certificado.getSelectedItem() instanceof OpcionCert cert)) {
                mensaje.setText("Elige un certificado.");
                return;
            }
            char[] pass = clave.getPassword();
            if (cert.tipo() == OpcionCert.Tipo.ARCHIVO && pass.length == 0) {
                mensaje.setText("Escribe la contraseña del certificado.");
                return;
            }
            habilitar(false);
            mensaje.setForeground(Color.DARK_GRAY);
            mensaje.setText("Validando el certificado…");
            boolean conQr = qr.isSelected();
            new SwingWorker<Abierto, Void>() {
                @Override protected Abierto doInBackground() throws Exception {
                    return abridor.abrir(cert, pass.length > 0 ? pass : null);
                }

                @Override protected void done() {
                    try {
                        Abierto a = get();
                        clave.setText("");
                        terminar(Optional.of(new Aprobacion(a, cert, conQr)));
                    } catch (Exception e) {
                        Arrays.fill(pass, '\0');
                        Throwable causa = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                        mensaje.setForeground(ROJO);
                        mensaje.setText("<html>" + escapar(causa.getMessage() != null ? causa.getMessage() : causa.toString()) + "</html>");
                        habilitar(true);
                        clave.selectAll();
                        clave.requestFocusInWindow();
                        pack();
                    }
                }
            }.execute();
        }

        private void habilitar(boolean si) {
            firmar.setEnabled(si);
            certificado.setEnabled(si);
            clave.setEnabled(si);
            qr.setEnabled(si);
        }

        private void terminar(Optional<Aprobacion> r) {
            resultado.complete(r);
            dispose();
        }

        private static String escapar(String t) {
            return t == null ? "" : t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}
