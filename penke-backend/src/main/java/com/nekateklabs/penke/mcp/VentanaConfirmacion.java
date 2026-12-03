package com.nekateklabs.penke.mcp;

import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * Ventana propia de Penké para confirmar una firma pedida por una IA: muestra
 * de cerca dónde queda el sello, deja elegir el certificado y pide la
 * contraseña. La contraseña solo vive en esta ventana y en la memoria del
 * proceso mientras se firma. Usa los colores y el símbolo de la app.
 */
public final class VentanaConfirmacion implements Confirmador {

    // Paleta de la app (src/index.css)
    static final Color AZUL = new Color(0x2563EB);
    static final Color AZUL_OSCURO = new Color(0x1D4ED8);
    static final Color AZUL_50 = new Color(0xEFF6FF);
    static final Color AZUL_100 = new Color(0xDBEAFE);
    static final Color VERDE = new Color(0x0E8F79);
    static final Color TINTA = new Color(0x0F172A);
    static final Color GRIS_700 = new Color(0x334155);
    static final Color GRIS_500 = new Color(0x64748B);
    static final Color GRIS_400 = new Color(0x94A3B8);
    static final Color GRIS_200 = new Color(0xE2E8F0);
    static final Color GRIS_100 = new Color(0xF1F5F9);
    static final Color GRIS_50 = new Color(0xF8FAFC);
    static final Color ROJO = new Color(0xB91C1C);
    static final Color ROJO_50 = new Color(0xFEF2F2);

    static final int SOMBRA = 18;
    static final int RADIO = 16;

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

    static Font fuente(int estilo, float tamano) {
        return new Font("Segoe UI", estilo, 1).deriveFont(estilo, tamano);
    }

    static Graphics2D suave(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g2;
    }

    static JLabel texto(String t, int estilo, float tamano, Color color) {
        JLabel l = new JLabel(t);
        l.setFont(fuente(estilo, tamano));
        l.setForeground(color);
        return l;
    }

    static String html(String t) {
        return t == null ? "" : t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // =====================================================================

    private static final class Dialogo extends JDialog {
        private final Solicitud solicitud;
        private final Abridor abridor;
        private final CompletableFuture<Optional<Aprobacion>> resultado;

        private final List<OpcionCert> opciones;
        private OpcionCert elegido;
        private final SelectorCert selector = new SelectorCert();
        private final JPasswordField clave = new JPasswordField();
        private final Campo campoClave = new Campo(clave);
        private final JLabel etiquetaClave = texto("Contraseña del certificado", Font.BOLD, 12.5f, GRIS_700);
        private final JLabel ayudaClave = texto(" ", Font.PLAIN, 12f, GRIS_500);
        private final Interruptor qr;
        private final Aviso aviso = new Aviso();
        private final Boton firmar = new Boton("Firmar", true);
        private final Boton cancelar = new Boton("Cancelar", false);
        private Point arrastre;

        Dialogo(Solicitud s, Abridor abridor, CompletableFuture<Optional<Aprobacion>> resultado) {
            super((java.awt.Frame) null, "Penké — Confirmar firma", true);
            this.solicitud = s;
            this.abridor = abridor;
            this.resultado = resultado;
            this.opciones = new ArrayList<>(s.opciones());
            this.elegido = s.sugerida() != null ? s.sugerida() : (opciones.isEmpty() ? null : opciones.get(0));
            this.qr = new Interruptor(s.qrVerificable());
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) {}

            setUndecorated(true);
            setBackground(new Color(0, 0, 0, 0));
            setAlwaysOnTop(true);
            setIconImages(List.of(Isotipo.imagen(16), Isotipo.imagen(32), Isotipo.imagen(64)));
            setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
            addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent e) { terminar(Optional.empty()); }
                @Override public void windowOpened(WindowEvent e) {
                    if (elegido == null) elegirArchivo(); else clave.requestFocusInWindow();
                }
            });
            resultado.whenComplete((r, e) -> SwingUtilities.invokeLater(this::dispose));

            Tarjeta tarjeta = new Tarjeta();
            tarjeta.setLayout(new BorderLayout());
            tarjeta.add(cabecera(), BorderLayout.NORTH);
            tarjeta.add(cuerpo(), BorderLayout.CENTER);
            tarjeta.add(pie(), BorderLayout.SOUTH);
            setContentPane(tarjeta);

            atajo(KeyEvent.VK_ESCAPE, () -> terminar(Optional.empty()));
            atajo(KeyEvent.VK_ENTER, this::intentar);
            cancelar.addActionListener(e -> terminar(Optional.empty()));
            firmar.addActionListener(e -> intentar());

            alCambiarCertificado();
            pack();
            setLocationRelativeTo(null);
        }

        private void atajo(int tecla, Runnable r) {
            String n = "atajo" + tecla;
            getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(tecla, 0), n);
            getRootPane().getActionMap().put(n, new AbstractAction() {
                @Override public void actionPerformed(java.awt.event.ActionEvent e) { if (firmar.isEnabled() || tecla == KeyEvent.VK_ESCAPE) r.run(); }
            });
        }

        // ------------------------------------------------------------ partes

        private JComponent cabecera() {
            JPanel c = new JPanel(new BorderLayout());
            c.setOpaque(false);
            c.setBorder(BorderFactory.createEmptyBorder(14, 22, 12, 14));

            JPanel marca = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            marca.setOpaque(false);
            marca.add(new Isotipo(26));
            marca.add(Box.createHorizontalStrut(10));
            marca.add(texto("Penké", Font.BOLD, 16f, TINTA));
            marca.add(Box.createHorizontalStrut(10));
            marca.add(new Etiqueta("Confirmar firma", AZUL_50, AZUL_OSCURO));
            c.add(marca, BorderLayout.WEST);

            Cerrar cerrar = new Cerrar();
            cerrar.addActionListener(e -> terminar(Optional.empty()));
            c.add(cerrar, BorderLayout.EAST);

            MouseAdapter mover = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { arrastre = e.getPoint(); }
                @Override public void mouseDragged(MouseEvent e) {
                    Point p = getLocation();
                    setLocation(p.x + e.getX() - arrastre.x, p.y + e.getY() - arrastre.y);
                }
            };
            c.addMouseListener(mover);
            c.addMouseMotionListener(mover);

            JPanel envoltura = new JPanel(new BorderLayout());
            envoltura.setOpaque(false);
            envoltura.add(c, BorderLayout.CENTER);
            envoltura.add(new Separador(), BorderLayout.SOUTH);
            return envoltura;
        }

        private JComponent cuerpo() {
            JPanel cuerpo = new JPanel(new BorderLayout(24, 0));
            cuerpo.setOpaque(false);
            cuerpo.setBorder(BorderFactory.createEmptyBorder(20, 22, 18, 22));
            cuerpo.add(columnaIzquierda(), BorderLayout.WEST);
            cuerpo.add(columnaDerecha(), BorderLayout.CENTER);
            return cuerpo;
        }

        private JComponent columnaIzquierda() {
            JPanel col = columna(300);
            col.add(izq(texto("DÓNDE QUEDA LA FIRMA", Font.BOLD, 11f, GRIS_500)));
            col.add(Box.createVerticalStrut(8));
            col.add(izq(new Recorte(solicitud.miniatura() != null ? solicitud.miniatura().png() : null, 300, 190)));
            if (solicitud.miniatura() != null) {
                col.add(Box.createVerticalStrut(6));
                col.add(izq(texto(solicitud.miniatura().pie(), Font.PLAIN, 12f, GRIS_500)));
            }
            col.add(Box.createVerticalStrut(14));
            int n = 1;
            for (Lugar l : solicitud.lugares()) {
                if (n > 4) {
                    col.add(izq(texto("y " + (solicitud.lugares().size() - 4) + " más", Font.PLAIN, 12f, GRIS_500)));
                    break;
                }
                col.add(izq(new FilaLugar(n++, l, 300)));
                col.add(Box.createVerticalStrut(10));
            }
            return col;
        }

        private JComponent columnaDerecha() {
            JPanel col = columna(340);
            col.add(izq(new Etiqueta("Pedido por un asistente de IA", new Color(0xFEF3C7), new Color(0x92400E))));
            col.add(Box.createVerticalStrut(10));
            JLabel doc = texto(solicitud.documento(), Font.BOLD, 16.5f, TINTA);
            doc.setText(medio(doc, solicitud.documento(), 340));
            doc.setToolTipText(solicitud.documento());
            col.add(izq(doc));
            col.add(Box.createVerticalStrut(3));
            col.add(izq(texto("<html><div style='width:330px'>" + html(solicitud.carpeta()) + "</div></html>",
                Font.PLAIN, 12f, GRIS_500)));

            List<String> datos = new ArrayList<>();
            if (!solicitud.razon().isBlank()) datos.add("Razón: " + solicitud.razon());
            if (!solicitud.localizacion().isBlank()) datos.add("Lugar: " + solicitud.localizacion());
            int firmas = solicitud.lugares().size();
            datos.add(0, firmas == 1 ? "1 firma con sello" : firmas + " firmas con sello");
            col.add(Box.createVerticalStrut(8));
            col.add(izq(texto(String.join("  ·  ", datos), Font.PLAIN, 12.5f, GRIS_700)));

            col.add(Box.createVerticalStrut(22));
            col.add(izq(texto("Certificado", Font.BOLD, 12.5f, GRIS_700)));
            col.add(Box.createVerticalStrut(6));
            col.add(izq(selector));

            col.add(Box.createVerticalStrut(16));
            col.add(izq(etiquetaClave));
            col.add(Box.createVerticalStrut(6));
            clave.setFont(fuente(Font.PLAIN, 14f));
            clave.setEchoChar('•');
            col.add(izq(campoClave));
            col.add(Box.createVerticalStrut(5));
            col.add(izq(ayudaClave));

            col.add(Box.createVerticalStrut(14));
            JPanel filaQr = new JPanel(new BorderLayout(12, 0));
            filaQr.setOpaque(false);
            filaQr.add(qr, BorderLayout.WEST);
            JPanel textosQr = new JPanel();
            textosQr.setOpaque(false);
            textosQr.setLayout(new BoxLayout(textosQr, BoxLayout.Y_AXIS));
            textosQr.add(izq(texto("QR verificable en línea", Font.BOLD, 12.5f, GRIS_700)));
            textosQr.add(izq(texto("Publica tu nombre y cédula en penke.nekateklabs.com", Font.PLAIN, 11.5f, GRIS_500)));
            filaQr.add(textosQr, BorderLayout.CENTER);
            filaQr.setMaximumSize(new Dimension(340, 40));
            col.add(izq(filaQr));

            col.add(Box.createVerticalStrut(14));
            col.add(izq(aviso));
            col.add(Box.createVerticalGlue());
            return col;
        }

        private JComponent pie() {
            JPanel p = new JPanel(new BorderLayout());
            p.setOpaque(false);
            p.add(new Separador(), BorderLayout.NORTH);

            JPanel fila = new JPanel(new BorderLayout());
            fila.setOpaque(false);
            fila.setBorder(BorderFactory.createEmptyBorder(12, 22, 14, 18));
            JPanel nota = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            nota.setOpaque(false);
            nota.add(new Candado());
            nota.add(Box.createHorizontalStrut(8));
            nota.add(texto("Tu contraseña se queda en esta computadora: la IA no la ve.", Font.PLAIN, 12f, GRIS_500));
            JPanel notaCentrada = new JPanel(new java.awt.GridBagLayout());
            notaCentrada.setOpaque(false);
            notaCentrada.add(nota);
            fila.add(notaCentrada, BorderLayout.WEST);

            JPanel botones = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
            botones.setOpaque(false);
            botones.add(cancelar);
            botones.add(firmar);
            fila.add(botones, BorderLayout.EAST);
            p.add(fila, BorderLayout.CENTER);
            return p;
        }

        private static JPanel columna(int ancho) {
            JPanel col = new JPanel() {
                @Override public Dimension getPreferredSize() { return new Dimension(ancho, super.getPreferredSize().height); }
            };
            col.setOpaque(false);
            col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
            return col;
        }

        private static <T extends JComponent> T izq(T c) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            return c;
        }

        // ------------------------------------------------------------ comportamiento

        private void alCambiarCertificado() {
            boolean token = elegido != null && elegido.tipo() == OpcionCert.Tipo.TOKEN;
            etiquetaClave.setText(token ? "PIN del token" : "Contraseña del certificado");
            ayudaClave.setText(token ? "Si lo dejas vacío, Windows te lo pedirá." : " ");
            selector.repaint();
            aviso.limpiar();
            clave.setText("");
            clave.requestFocusInWindow();
        }

        private void elegirArchivo() {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("Elige tu certificado de firma");
            fc.setFileFilter(new FileNameExtensionFilter("Certificado de firma (.p12, .pfx)", "p12", "pfx"));
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                OpcionCert nuevo = OpcionCert.archivo(fc.getSelectedFile().getAbsolutePath(), fc.getSelectedFile().getName());
                opciones.add(0, nuevo);
                elegido = nuevo;
                alCambiarCertificado();
            }
        }

        private void intentar() {
            if (elegido == null) {
                aviso.error("Elige el certificado con el que vas a firmar.");
                return;
            }
            OpcionCert cert = elegido;
            char[] pass = clave.getPassword();
            if (cert.tipo() == OpcionCert.Tipo.ARCHIVO && pass.length == 0) {
                aviso.error("Escribe la contraseña de tu certificado.");
                campoClave.error(true);
                clave.requestFocusInWindow();
                return;
            }
            ocupado(true);
            aviso.info("Validando el certificado con la entidad emisora…");
            boolean conQr = qr.encendido();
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
                        ocupado(false);
                        aviso.error(causa.getMessage() != null ? causa.getMessage() : causa.toString());
                        campoClave.error(true);
                        clave.selectAll();
                        clave.requestFocusInWindow();
                    }
                }
            }.execute();
        }

        private void ocupado(boolean si) {
            firmar.setEnabled(!si);
            firmar.setText(si ? "Validando…" : "Firmar");
            selector.setEnabled(!si);
            clave.setEnabled(!si);
            qr.setEnabled(!si);
        }

        private void terminar(Optional<Aprobacion> r) {
            resultado.complete(r);
            dispose();
        }

        // ------------------------------------------------------------ selector de certificado

        private final class SelectorCert extends JButton {
            SelectorCert() {
                setContentAreaFilled(false);
                setBorderPainted(false);
                setFocusPainted(false);
                setOpaque(false);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                setPreferredSize(new Dimension(340, 54));
                setMaximumSize(new Dimension(340, 54));
                addActionListener(e -> menu());
                addMouseListener(new MouseAdapter() {
                    @Override public void mouseEntered(MouseEvent e) { repaint(); }
                    @Override public void mouseExited(MouseEvent e) { repaint(); }
                });
            }

            private void menu() {
                JPopupMenu m = new JPopupMenu();
                m.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(GRIS_200), BorderFactory.createEmptyBorder(4, 0, 4, 0)));
                m.setBackground(Color.WHITE);
                for (OpcionCert o : opciones) {
                    JMenuItem it = item(nombre(o), detalle(o), o.equals(elegido));
                    it.addActionListener(e -> { elegido = o; alCambiarCertificado(); });
                    m.add(it);
                }
                if (!opciones.isEmpty()) m.addSeparator();
                JMenuItem otro = item("Buscar otro archivo…", ".p12 o .pfx en esta computadora", false);
                otro.addActionListener(e -> elegirArchivo());
                m.add(otro);
                m.setPreferredSize(new Dimension(getWidth(), m.getPreferredSize().height));
                m.show(this, 0, getHeight() + 4);
            }

            private JMenuItem item(String titulo, String sub, boolean actual) {
                JMenuItem it = new JMenuItem("<html><b style='color:#0F172A'>" + html(titulo)
                    + "</b><br><span style='color:#64748B'>" + html(sub) + "</span></html>");
                it.setFont(fuente(Font.PLAIN, 12.5f));
                it.setBackground(actual ? AZUL_50 : Color.WHITE);
                it.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
                return it;
            }

            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = suave(g);
                int w = getWidth(), h = getHeight();
                boolean encima = getModel().isRollover() && isEnabled();
                g2.setColor(encima ? GRIS_50 : Color.WHITE);
                g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 12, 12));
                g2.setColor(encima ? GRIS_400 : GRIS_200);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 12, 12));

                // Ícono: tarjeta (archivo) o llave USB (token)
                int ix = 12, iy = (h - 30) / 2;
                g2.setColor(AZUL_50);
                g2.fill(new RoundRectangle2D.Float(ix, iy, 30, 30, 9, 9));
                g2.setColor(AZUL);
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                if (elegido != null && elegido.tipo() == OpcionCert.Tipo.TOKEN) {
                    g2.draw(new RoundRectangle2D.Float(ix + 11, iy + 7, 8, 13, 3, 3));
                    g2.drawLine(ix + 13, iy + 20, ix + 13, iy + 23);
                    g2.drawLine(ix + 17, iy + 20, ix + 17, iy + 23);
                } else {
                    g2.draw(new RoundRectangle2D.Float(ix + 7, iy + 9, 16, 12, 3, 3));
                    g2.fillOval(ix + 10, iy + 12, 4, 4);
                    g2.drawLine(ix + 16, iy + 13, ix + 20, iy + 13);
                    g2.drawLine(ix + 10, iy + 18, ix + 20, iy + 18);
                }

                int tx = ix + 42;
                if (elegido == null) {
                    g2.setFont(fuente(Font.PLAIN, 13f));
                    g2.setColor(GRIS_500);
                    g2.drawString("Elige tu certificado…", tx, h / 2 + 5);
                } else {
                    g2.setFont(fuente(Font.BOLD, 13f));
                    g2.setColor(TINTA);
                    g2.drawString(recortar(g2, nombre(elegido), w - tx - 34), tx, h / 2 - 3);
                    g2.setFont(fuente(Font.PLAIN, 11.5f));
                    g2.setColor(GRIS_500);
                    g2.drawString(recortar(g2, detalle(elegido), w - tx - 34), tx, h / 2 + 13);
                }
                // Flecha
                g2.setColor(GRIS_500);
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int ax = w - 22, ay = h / 2 - 2;
                g2.drawPolyline(new int[]{ax - 5, ax, ax + 5}, new int[]{ay, ay + 5, ay}, 3);
                g2.dispose();
            }
        }

        /** Recorta por el medio para que se vea el principio y el final del nombre. */
        private static String medio(JLabel l, String t, int ancho) {
            java.awt.FontMetrics fm = l.getFontMetrics(l.getFont());
            if (fm.stringWidth(t) <= ancho) return t;
            int a = t.length() / 2, b = t.length() / 2;
            while (a > 1 && fm.stringWidth(t.substring(0, a) + "…" + t.substring(b)) > ancho) { a--; b++; }
            return t.substring(0, a) + "…" + t.substring(b);
        }

        private static String nombre(OpcionCert o) {
            String e = o.etiqueta();
            int i = e.indexOf(" — ");
            return i > 0 ? e.substring(0, i) : e;
        }

        private static String detalle(OpcionCert o) {
            if (o.tipo() == OpcionCert.Tipo.TOKEN) return "Token USB · almacén de Windows";
            return java.nio.file.Path.of(o.ruta()).getFileName() + " · " + java.nio.file.Path.of(o.ruta()).getParent();
        }

        private static String recortar(Graphics2D g, String t, int ancho) {
            if (g.getFontMetrics().stringWidth(t) <= ancho) return t;
            while (t.length() > 1 && g.getFontMetrics().stringWidth(t + "…") > ancho) t = t.substring(0, t.length() - 1);
            return t + "…";
        }
    }

    // =====================================================================
    // Piezas de la interfaz

    /** Fondo: tarjeta blanca redondeada con sombra suave. */
    private static final class Tarjeta extends JPanel {
        Tarjeta() {
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(SOMBRA - 4, SOMBRA, SOMBRA + 4, SOMBRA));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            int w = getWidth(), h = getHeight();
            for (int i = SOMBRA; i > 0; i--) {
                float a = 0.10f * (1f - (float) i / SOMBRA);
                g2.setColor(new Color(15, 23, 42, Math.round(a * a * 255 * 2.2f)));
                g2.fill(new RoundRectangle2D.Float(SOMBRA - i, SOMBRA - i + 4, w - 2 * (SOMBRA - i), h - 2 * (SOMBRA - i) - 4,
                    RADIO + i, RADIO + i));
            }
            Shape tarjeta = new RoundRectangle2D.Float(SOMBRA, SOMBRA - 4, w - 2 * SOMBRA, h - 2 * SOMBRA, RADIO * 2, RADIO * 2);
            g2.setColor(Color.WHITE);
            g2.fill(tarjeta);
            g2.setColor(GRIS_200);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(tarjeta);
            g2.dispose();
        }
    }

    /** Símbolo de Penké: una huella de un solo trazo que termina en la línea de firma y un punto. */
    static final class Isotipo extends JComponent {
        // Caja del símbolo en sus unidades de diseño (ver marketing/logo-2026)
        private static final float X = 9.38f, Y = 12.20f, ANCHO = 112.74f, ALTO = 103.92f;
        private static final float XC = 7.18f, YC = 10.00f, LADO_C = 122.42f;
        static final Color MARCA = new Color(0x3D5AFE);
        private static final Color TINTA_MARCA = new Color(0x141414);
        private final int alto;

        Isotipo(int alto) {
            this.alto = alto;
            setPreferredSize(new Dimension(Math.round(alto * ANCHO / ALTO), alto));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            pintar(g2, 0, 0, alto);
            g2.dispose();
        }

        /** La huella completa (6 surcos), en tinta con el punto azul. */
        static void pintar(Graphics2D g2, float x, float y, float alto) {
            float k = alto / ALTO;
            Graphics2D g = (Graphics2D) g2.create();
            g.translate(x, y);
            g.scale(k, k);
            g.translate(-X, -Y);
            g.setColor(TINTA_MARCA);
            g.setStroke(new BasicStroke(3.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(huella());
            g.setColor(MARCA);
            float r = 5.82f;
            g.fill(new java.awt.geom.Ellipse2D.Float(114f - r, 108f - r, 2 * r, 2 * r));
            g.dispose();
        }

        private static Path2D huella() {
            Path2D p = new Path2D.Float();
            p.moveTo(55.44f, 92.56f);
            p.lineTo(49.46f, 68.59f);
            p.curveTo(47.65f, 61.32f, 59.29f, 58.41f, 61.10f, 65.69f);
            p.lineTo(67.08f, 89.66f);
            p.curveTo(67.54f, 91.48f, 69.38f, 92.59f, 71.20f, 92.14f);
            p.curveTo(73.03f, 91.68f, 74.14f, 89.83f, 73.68f, 88.01f);
            p.lineTo(66.96f, 61.08f);
            p.curveTo(63.09f, 45.55f, 38.25f, 51.75f, 42.12f, 67.27f);
            p.lineTo(48.84f, 94.21f);
            p.curveTo(49.29f, 96.03f, 48.18f, 97.88f, 46.36f, 98.33f);
            p.curveTo(44.54f, 98.78f, 42.69f, 97.67f, 42.24f, 95.85f);
            p.lineTo(34.78f, 65.95f);
            p.curveTo(28.86f, 42.17f, 66.89f, 32.69f, 72.82f, 56.46f);
            p.lineTo(80.28f, 86.37f);
            p.curveTo(80.74f, 88.19f, 82.58f, 89.30f, 84.40f, 88.84f);
            p.curveTo(86.22f, 88.38f, 87.33f, 86.54f, 86.87f, 84.72f);
            p.lineTo(78.68f, 51.85f);
            p.curveTo(70.69f, 19.83f, 19.46f, 32.60f, 27.45f, 64.62f);
            p.lineTo(35.64f, 97.50f);
            p.curveTo(36.09f, 99.32f, 34.98f, 101.17f, 33.16f, 101.62f);
            p.curveTo(31.34f, 102.07f, 29.49f, 100.96f, 29.04f, 99.14f);
            p.lineTo(20.11f, 63.30f);
            p.curveTo(10.07f, 23.03f, 74.50f, 6.97f, 84.53f, 47.23f);
            p.lineTo(93.47f, 83.08f);
            p.curveTo(93.93f, 84.90f, 95.77f, 86.01f, 97.59f, 85.55f);
            p.curveTo(99.42f, 85.10f, 100.53f, 83.25f, 100.07f, 81.43f);
            p.lineTo(90.39f, 42.62f);
            p.curveTo(78.30f, -5.89f, 0.67f, 13.46f, 12.77f, 61.97f);
            p.lineTo(22.45f, 100.79f);
            p.curveTo(24.45f, 108.00f, 28.45f, 108.00f, 38.45f, 108.00f);
            p.lineTo(104.00f, 108.00f);
            return p;
        }

        /** Versión de 4 surcos y trazo grueso, legible a 16–64 px. */
        private static Path2D huellaChica() {
            Path2D p = new Path2D.Float();
            p.moveTo(53.50f, 93.04f);
            p.lineTo(47.30f, 68.20f);
            p.curveTo(44.88f, 58.50f, 60.41f, 54.63f, 62.83f, 64.33f);
            p.lineTo(69.02f, 89.17f);
            p.curveTo(69.73f, 92.03f, 72.63f, 93.77f, 75.48f, 93.05f);
            p.curveTo(78.34f, 92.34f, 80.08f, 89.45f, 79.37f, 86.59f);
            p.lineTo(72.02f, 57.10f);
            p.curveTo(66.37f, 34.46f, 30.15f, 43.49f, 35.79f, 66.13f);
            p.lineTo(43.15f, 95.62f);
            p.curveTo(43.87f, 98.48f, 42.13f, 101.37f, 39.27f, 102.09f);
            p.curveTo(36.41f, 102.81f, 33.52f, 101.07f, 32.80f, 98.21f);
            p.lineTo(24.28f, 64.05f);
            p.curveTo(15.41f, 28.47f, 72.33f, 14.28f, 81.20f, 49.86f);
            p.lineTo(89.72f, 84.01f);
            p.curveTo(90.43f, 86.87f, 93.33f, 88.61f, 96.19f, 87.89f);
            p.curveTo(99.04f, 87.18f, 100.78f, 84.29f, 100.07f, 81.43f);
            p.lineTo(90.39f, 42.62f);
            p.curveTo(78.30f, -5.89f, 0.67f, 13.46f, 12.77f, 61.97f);
            p.lineTo(22.45f, 100.79f);
            p.curveTo(24.45f, 108.00f, 28.45f, 108.00f, 38.45f, 108.00f);
            p.lineTo(104.00f, 108.00f);
            return p;
        }

        /** Ícono cuadrado para la barra de tareas: fondo azul de la marca y la huella en blanco. */
        static BufferedImage imagen(int lado) {
            BufferedImage img = new BufferedImage(lado, lado, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = suave(img.getGraphics());
            g.setColor(MARCA);
            float radio = lado * 0.225f * 2;
            g.fill(new RoundRectangle2D.Float(0, 0, lado, lado, radio, radio));
            float interior = lado * 0.72f;
            float k = interior / LADO_C;
            g.translate((lado - interior) / 2f, (lado - interior) / 2f);
            g.scale(k, k);
            g.translate(-XC, -YC);
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(huellaChica());
            float r = 11.1f;
            g.fill(new java.awt.geom.Ellipse2D.Float(114f - r, 108f - r, 2 * r, 2 * r));
            g.dispose();
            return img;
        }
    }

    /** Píldora de texto. */
    private static final class Etiqueta extends JLabel {
        private final Color fondo;

        Etiqueta(String t, Color fondo, Color tinta) {
            super(t);
            this.fondo = fondo;
            setFont(fuente(Font.BOLD, 11.5f));
            setForeground(tinta);
            setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
            setMaximumSize(getPreferredSize());
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            g2.setColor(fondo);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), getHeight(), getHeight()));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Recorte de la página con el sello, en un marco redondeado. */
    private static final class Recorte extends JComponent {
        private final BufferedImage img;

        Recorte(byte[] png, int ancho, int alto) {
            BufferedImage i = null;
            try { if (png != null) i = ImageIO.read(new ByteArrayInputStream(png)); } catch (Exception ignored) {}
            this.img = i;
            setPreferredSize(new Dimension(ancho, alto));
            setMaximumSize(new Dimension(ancho, alto));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            int w = getWidth(), h = getHeight();
            Shape marco = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 14, 14);
            g2.setColor(GRIS_100);
            g2.fill(marco);
            if (img != null) {
                double k = Math.min((double) w / img.getWidth(), (double) h / img.getHeight());
                int iw = (int) Math.round(img.getWidth() * k), ih = (int) Math.round(img.getHeight() * k);
                Graphics2D c = (Graphics2D) g2.create();
                c.clip(marco);
                c.setColor(Color.WHITE);
                c.fillRect(0, 0, w, h);
                c.drawImage(img, (w - iw) / 2, (h - ih) / 2, iw, ih, null);
                c.dispose();
            } else {
                g2.setFont(fuente(Font.PLAIN, 12f));
                g2.setColor(GRIS_500);
                String t = "Vista no disponible";
                g2.drawString(t, (w - g2.getFontMetrics().stringWidth(t)) / 2, h / 2);
            }
            g2.setColor(GRIS_200);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(marco);
            g2.dispose();
        }
    }

    /** Un lugar de firma con su número en un círculo azul. */
    private static final class FilaLugar extends JPanel {
        FilaLugar(int n, Lugar l, int ancho) {
            super(new BorderLayout(10, 0));
            setOpaque(false);
            JComponent num = new JComponent() {
                @Override protected void paintComponent(Graphics g) {
                    Graphics2D g2 = suave(g);
                    g2.setColor(AZUL);
                    g2.fillOval(0, 1, 22, 22);
                    g2.setColor(Color.WHITE);
                    g2.setFont(fuente(Font.BOLD, 11.5f));
                    String t = String.valueOf(n);
                    g2.drawString(t, 11 - g2.getFontMetrics().stringWidth(t) / 2f, 16.5f);
                    g2.dispose();
                }
            };
            num.setPreferredSize(new Dimension(22, 24));
            JPanel numArriba = new JPanel(new BorderLayout());
            numArriba.setOpaque(false);
            numArriba.add(num, BorderLayout.NORTH);
            add(numArriba, BorderLayout.WEST);

            JPanel t = new JPanel();
            t.setOpaque(false);
            t.setLayout(new BoxLayout(t, BoxLayout.Y_AXIS));
            JLabel titulo = texto(l.titulo(), Font.BOLD, 12.5f, TINTA);
            JLabel detalle = texto("<html><div style='width:" + (ancho - 70) + "px'>" + html(l.detalle()) + "</div></html>",
                Font.PLAIN, 12f, GRIS_500);
            titulo.setAlignmentX(LEFT_ALIGNMENT);
            detalle.setAlignmentX(LEFT_ALIGNMENT);
            t.add(titulo);
            t.add(detalle);
            add(t, BorderLayout.CENTER);
            setMaximumSize(new Dimension(ancho, getPreferredSize().height));
        }
    }

    /** Campo de texto redondeado con anillo de foco azul (o rojo si hay error). */
    private static final class Campo extends JPanel {
        private boolean conFoco, conError;

        Campo(JPasswordField f) {
            super(new BorderLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
            f.setBorder(BorderFactory.createEmptyBorder());
            f.setOpaque(false);
            f.setForeground(TINTA);
            f.setCaretColor(AZUL);
            add(f, BorderLayout.CENTER);
            setPreferredSize(new Dimension(340, 42));
            setMaximumSize(new Dimension(340, 42));
            f.addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { conFoco = true; repaint(); }
                @Override public void focusLost(FocusEvent e) { conFoco = false; repaint(); }
            });
            f.addKeyListener(new java.awt.event.KeyAdapter() {
                @Override public void keyTyped(java.awt.event.KeyEvent e) { error(false); }
            });
        }

        void error(boolean si) { conError = si; repaint(); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            int w = getWidth(), h = getHeight();
            Color anillo = conError ? ROJO : conFoco ? AZUL : null;
            if (anillo != null) {
                g2.setColor(new Color(anillo.getRed(), anillo.getGreen(), anillo.getBlue(), 40));
                g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 14, 14));
            }
            g2.setColor(Color.WHITE);
            g2.fill(new RoundRectangle2D.Float(2.5f, 2.5f, w - 5, h - 5, 10, 10));
            g2.setColor(anillo != null ? anillo : GRIS_200);
            g2.setStroke(new BasicStroke(anillo != null ? 1.5f : 1f));
            g2.draw(new RoundRectangle2D.Float(2.5f, 2.5f, w - 5, h - 5, 10, 10));
            g2.dispose();
        }
    }

    /** Interruptor de encendido/apagado. */
    private static final class Interruptor extends JComponent {
        private boolean on;

        Interruptor(boolean on) {
            this.on = on;
            setPreferredSize(new Dimension(38, 22));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (isEnabled()) { Interruptor.this.on = !Interruptor.this.on; repaint(); }
                }
            });
        }

        boolean encendido() { return on; }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            g2.setColor(on ? AZUL : new Color(0xCBD5E1));
            g2.fill(new RoundRectangle2D.Float(0, 2, 38, 20, 20, 20));
            g2.setColor(Color.WHITE);
            g2.fillOval(on ? 20 : 2, 4, 16, 16);
            g2.dispose();
        }
    }

    /** Mensaje de estado: error en rojo o información en azul. */
    private static final class Aviso extends JLabel {
        private Color fondo;

        Aviso() {
            setFont(fuente(Font.PLAIN, 12.5f));
            setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
            setMaximumSize(new Dimension(340, 80));
            limpiar();
        }

        void limpiar() { fondo = null; setText(" "); setVisible(false); }

        void error(String t) { mostrar(t, ROJO_50, ROJO); }

        void info(String t) { mostrar(t, AZUL_50, AZUL_OSCURO); }

        private void mostrar(String t, Color f, Color tinta) {
            fondo = f;
            setForeground(tinta);
            setText("<html><div style='width:310px'>" + html(t) + "</div></html>");
            setVisible(true);
            Component raiz = SwingUtilities.getRoot(this);
            if (raiz instanceof JDialog d) d.pack();
        }

        @Override protected void paintComponent(Graphics g) {
            if (fondo != null) {
                Graphics2D g2 = suave(g);
                g2.setColor(fondo);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 10, 10));
                g2.dispose();
            }
            super.paintComponent(g);
        }
    }

    /** Botón redondeado: primario (azul) o secundario (contorno). */
    private static final class Boton extends JButton {
        private final boolean primario;

        Boton(String t, boolean primario) {
            super(t);
            this.primario = primario;
            setFont(fuente(Font.BOLD, 13f));
            setForeground(primario ? Color.WHITE : GRIS_700);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(primario ? 124 : 104, 38));
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            int w = getWidth(), h = getHeight();
            boolean encima = getModel().isRollover() && isEnabled();
            Shape forma = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 10, 10);
            if (primario) {
                g2.setColor(!isEnabled() ? new Color(0x93C5FD) : encima ? AZUL_OSCURO : AZUL);
                g2.fill(forma);
            } else {
                g2.setColor(encima ? GRIS_50 : Color.WHITE);
                g2.fill(forma);
                g2.setColor(GRIS_200);
                g2.draw(forma);
            }
            g2.setFont(getFont());
            g2.setColor(getForeground());
            int tw = g2.getFontMetrics().stringWidth(getText());
            g2.drawString(getText(), (w - tw) / 2f, h / 2f + g2.getFontMetrics().getAscent() / 2f - 2);
            g2.dispose();
        }
    }

    /** Botón de cerrar (×) de la cabecera. */
    private static final class Cerrar extends JButton {
        Cerrar() {
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(32, 32));
            setToolTipText("Cancelar");
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            if (getModel().isRollover()) {
                g2.setColor(GRIS_100);
                g2.fill(new RoundRectangle2D.Float(0, 0, 32, 32, 10, 10));
            }
            g2.setColor(GRIS_500);
            g2.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(11, 11, 21, 21);
            g2.drawLine(21, 11, 11, 21);
            g2.dispose();
        }
    }

    /** Candado verde de la nota de privacidad. */
    private static final class Candado extends JComponent {
        Candado() { setPreferredSize(new Dimension(14, 16)); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = suave(g);
            g2.setColor(VERDE);
            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawArc(3, 1, 8, 9, 0, 180);
            g2.drawLine(3, 5, 3, 7);
            g2.drawLine(11, 5, 11, 7);
            g2.fill(new RoundRectangle2D.Float(1, 7, 12, 9, 3, 3));
            g2.dispose();
        }
    }

    /** Línea fina de separación. */
    private static final class Separador extends JComponent {
        Separador() { setPreferredSize(new Dimension(1, 1)); }

        @Override protected void paintComponent(Graphics g) {
            g.setColor(GRIS_100);
            g.fillRect(0, 0, getWidth(), 1);
        }
    }

}
