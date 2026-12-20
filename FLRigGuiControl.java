//
//  S P Smith 2026 - CopyLeft G0FOZ
//


import org.apache.xmlrpc.client.XmlRpcClient;
import org.apache.xmlrpc.client.XmlRpcClientConfigImpl;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

// --- Custom LED Component Class ---
class LedIndicator extends JPanel {
    private String label;
    private Color color;

    public LedIndicator(String label, Color color) {
        this.label = label;
        this.color = color;
        setPreferredSize(new Dimension(92, 26));
        setOpaque(false);
    }

    public void setState(String label, Color color) {
        this.label = label;
        this.color = color;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g2.setColor(color);
        g2.fillOval(4, 5, 16, 16);
        g2.setColor(Color.DARK_GRAY);
        g2.drawOval(4, 5, 16, 16);

        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(Color.BLACK);
        g2.drawString(label, 26, 18);

        g2.dispose();
    }
}

// --- Custom Analog Meter Component with Peak Hold & Redline Zone ---
class AnalogMeter extends JPanel {
    private final String title;
    private final String unit;
    private final double minVal;
    private final double maxVal;
    private final double warnStartVal;
    private double currentVal;
    private double peakVal;
    private long peakTimestampMs;

    private static final long PEAK_HOLD_MS = 1800;

    public AnalogMeter(String title, String unit, double minVal, double maxVal, double warnStartVal) {
        this.title = title;
        this.unit = unit;
        this.minVal = minVal;
        this.maxVal = maxVal;
        this.warnStartVal = warnStartVal;
        this.currentVal = minVal;
        this.peakVal = minVal;
        setPreferredSize(new Dimension(245, 145));
        setBackground(new Color(245, 243, 235));
        setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY, 2));
    }

    public void setValue(double value) {
        double clamped = Math.min(Math.max(value, minVal), maxVal);
        long now = System.currentTimeMillis();
        if (clamped >= peakVal || (now - peakTimestampMs) > PEAK_HOLD_MS) {
            peakVal = clamped;
            peakTimestampMs = now;
        } else {
            // Gentle decay after hold window approaches
            peakVal = Math.max(clamped, peakVal - (maxVal - minVal) * 0.015);
        }
        this.currentVal = clamped;
        repaint();
    }

    public void resetPeak() {
        this.peakVal = this.currentVal;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();

        int pivotX = w / 2;
        int pivotY = h - 18;
        int radius = (int) (Math.min(w, h) * 0.76);

        double startAngle = -135.0;
        double endAngle = -45.0;

        // Draw Main Scale Arc
        g2.setColor(Color.BLACK);
        g2.setStroke(new BasicStroke(2f));
        g2.drawArc(pivotX - radius, pivotY - radius, radius * 2, radius * 2, 45, 90);

        // Draw Warning / Redline Arc Zone if configured
        if (warnStartVal > minVal && warnStartVal < maxVal) {
            double warnFrac = (warnStartVal - minVal) / (maxVal - minVal);
            int warnArcDeg = (int) Math.round((1.0 - warnFrac) * 90.0);
            g2.setColor(new Color(200, 40, 40));
            g2.setStroke(new BasicStroke(3.5f));
            g2.drawArc(pivotX - radius, pivotY - radius, radius * 2, radius * 2, 45, warnArcDeg);
        }

        // Draw Ticks and Scale Numbers
        int ticks = 5;
        g2.setColor(Color.BLACK);
        for (int i = 0; i <= ticks; i++) {
            double fraction = (double) i / ticks;
            double angleDeg = startAngle + fraction * (endAngle - startAngle);
            double angleRad = Math.toRadians(angleDeg);

            int x1 = pivotX + (int) ((radius - 9) * Math.cos(angleRad));
            int y1 = pivotY + (int) ((radius - 9) * Math.sin(angleRad));
            int x2 = pivotX + (int) (radius * Math.cos(angleRad));
            int y2 = pivotY + (int) (radius * Math.sin(angleRad));

            g2.setStroke(new BasicStroke(2f));
            g2.drawLine(x1, y1, x2, y2);

            double labelVal = minVal + fraction * (maxVal - minVal);
            int lx = pivotX + (int) ((radius - 23) * Math.cos(angleRad));
            int ly = pivotY + (int) ((radius - 23) * Math.sin(angleRad));

            g2.setFont(new Font("SansSerif", Font.PLAIN, 10));
            String lblStr = (maxVal - minVal <= 10)
                    ? String.format("%.1f", labelVal)
                    : String.format("%.0f", labelVal);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(lblStr, lx - fm.stringWidth(lblStr) / 2, ly + fm.getAscent() / 2 - 2);
        }

        // Draw Peak-Hold Marker (Blue tick inside arc)
        if (peakVal > minVal + 0.01) {
            double peakNorm = (peakVal - minVal) / (maxVal - minVal);
            double peakRad = Math.toRadians(startAngle + peakNorm * (endAngle - startAngle));
            int px1 = pivotX + (int) ((radius - 13) * Math.cos(peakRad));
            int py1 = pivotY + (int) ((radius - 13) * Math.sin(peakRad));
            int px2 = pivotX + (int) ((radius + 2) * Math.cos(peakRad));
            int py2 = pivotY + (int) ((radius + 2) * Math.sin(peakRad));
            g2.setColor(new Color(30, 90, 200));
            g2.setStroke(new BasicStroke(2.5f));
            g2.drawLine(px1, py1, px2, py2);
        }

        // Draw Live Needle
        double normVal = (currentVal - minVal) / (maxVal - minVal);
        double needleAngleDeg = startAngle + normVal * (endAngle - startAngle);
        double needleAngleRad = Math.toRadians(needleAngleDeg);

        int needleX = pivotX + (int) ((radius - 5) * Math.cos(needleAngleRad));
        int needleY = pivotY + (int) ((radius - 5) * Math.sin(needleAngleRad));

        g2.setColor(new Color(185, 0, 0));
        g2.setStroke(new BasicStroke(2.2f));
        g2.drawLine(pivotX, pivotY, needleX, needleY);

        // Draw Needle Pivot Knob
        g2.setColor(Color.BLACK);
        g2.fillOval(pivotX - 6, pivotY - 6, 12, 12);

        // Title and Live/Peak Value Readout
        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(title, (w - fm.stringWidth(title)) / 2, 18);

        g2.setFont(new Font("Monospaced", Font.BOLD, 12));
        String valText = String.format("%.1f %s (Pk %.1f)", currentVal, unit, peakVal);
        fm = g2.getFontMetrics();
        g2.setColor(currentVal >= warnStartVal && warnStartVal > minVal
                ? new Color(175, 20, 20)
                : new Color(20, 80, 20));
        g2.drawString(valText, (w - fm.stringWidth(valText)) / 2, h - 24);

        g2.dispose();
    }
}

//--- Dedicated Amateur Radio S-Meter Component (S1-S9 + dB over S9) ---
class SMeter extends JPanel {
 private final String title;
 private double currentVal = 0.0; // FLRig 0..100 scale (50 = S9, 100 = S9+60dB)
 private double peakVal = 0.0;
 private long peakTimestampMs = 0L;

 private static final long PEAK_HOLD_MS = 1800L;
 private static final double START_ANGLE_DEG = -138.0; // S0 (left)
 private static final double MID_ANGLE_DEG   = -90.0;  // S9 (top center)
 private static final double END_ANGLE_DEG   = -42.0;  // S9+60dB (right)

 public SMeter(String title) {
     this.title = title;
     setPreferredSize(new Dimension(245, 145));
     setBackground(new Color(245, 243, 235));
     setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY, 2));
 }

 public void setValue(double flrigSmeterVal) {
     double clamped = Math.min(Math.max(flrigSmeterVal, 0.0), 100.0);
     long now = System.currentTimeMillis();
     if (clamped >= peakVal || (now - peakTimestampMs) > PEAK_HOLD_MS) {
         peakVal = clamped;
         peakTimestampMs = now;
     } else {
         peakVal = Math.max(clamped, peakVal - 1.5);
     }
     this.currentVal = clamped;
     repaint();
 }

 public static String formatSignalText(double val) {
     double clamped = Math.min(Math.max(val, 0.0), 100.0);
     if (clamped < 49.5) {
         double sUnits = (clamped / 50.0) * 9.0;
         if (sUnits < 0.2) {
             return "S0";
         }
         return String.format("S%.1f", sUnits);
     }
     int dbOver9 = (int) Math.round(((clamped - 50.0) / 50.0) * 60.0);
     return dbOver9 <= 0 ? "S9" : String.format("S9+%ddB", dbOver9);
 }

 @Override
 protected void paintComponent(Graphics g) {
     super.paintComponent(g);
     Graphics2D g2 = (Graphics2D) g.create();
     g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

     int w = getWidth();
     int h = getHeight();

     int pivotX = w / 2;
     int pivotY = h - 16;
     int radius = (int) Math.min(w * 0.45, h * 0.74);

     Color redZoneColor = new Color(195, 30, 30);

     // 1. Draw S0..S9 Arc (Left half: 90 deg counter-clockwise to 138 deg)
     g2.setColor(Color.BLACK);
     g2.setStroke(new BasicStroke(2.0f));
     g2.drawArc(pivotX - radius, pivotY - radius, radius * 2, radius * 2, 90, 48);

     // Subtle inner scale rail for classic analog look
     int innerRail = radius - 3;
     g2.setStroke(new BasicStroke(0.9f));
     g2.drawArc(pivotX - innerRail, pivotY - innerRail, innerRail * 2, innerRail * 2, 90, 48);

     // 2. Draw S9..+60dB Redline Arc (Right half: 42 deg counter-clockwise to 90 deg)
     g2.setColor(redZoneColor);
     g2.setStroke(new BasicStroke(3.5f));
     g2.drawArc(pivotX - radius, pivotY - radius, radius * 2, radius * 2, 42, 48);

     // 3. Draw S-Unit Ticks (S0..S9 across 0%..50% deflection)
     g2.setColor(Color.BLACK);
     for (int s = 0; s <= 9; s++) {
         double frac = (s / 9.0) * 0.5;
         double angleDeg = START_ANGLE_DEG + frac * (END_ANGLE_DEG - START_ANGLE_DEG);
         double rad = Math.toRadians(angleDeg);

         boolean isMajor = (s % 2 == 1); // Label 1, 3, 5, 7, 9
         int tickLen = isMajor ? 10 : 6;
         g2.setStroke(new BasicStroke(isMajor ? 2.0f : 1.3f));

         int x1 = pivotX + (int) Math.round((radius - tickLen) * Math.cos(rad));
         int y1 = pivotY + (int) Math.round((radius - tickLen) * Math.sin(rad));
         int x2 = pivotX + (int) Math.round(radius * Math.cos(rad));
         int y2 = pivotY + (int) Math.round(radius * Math.sin(rad));
         g2.drawLine(x1, y1, x2, y2);

         if (isMajor) {
             String lbl = String.valueOf(s);
             g2.setFont(new Font("SansSerif", s == 9 ? Font.BOLD : Font.PLAIN, 10));
             FontMetrics fm = g2.getFontMetrics();
             int lx = pivotX + (int) Math.round((radius - 20) * Math.cos(rad));
             int ly = pivotY + (int) Math.round((radius - 20) * Math.sin(rad));
             g2.drawString(lbl, lx - fm.stringWidth(lbl) / 2, ly + fm.getAscent() / 2 - 1);
         }
     }

     // 4. Draw dB-over-S9 Ticks (+10..+60 dB across 50%..100% deflection)
     g2.setColor(redZoneColor);
     for (int db = 10; db <= 60; db += 10) {
         double frac = 0.5 + (db / 60.0) * 0.5;
         double angleDeg = START_ANGLE_DEG + frac * (END_ANGLE_DEG - START_ANGLE_DEG);
         double rad = Math.toRadians(angleDeg);

         boolean isMajor = (db % 20 == 0); // Label +20, +40, +60
         int tickLen = isMajor ? 10 : 6;
         g2.setStroke(new BasicStroke(isMajor ? 2.0f : 1.3f));

         int x1 = pivotX + (int) Math.round((radius - tickLen) * Math.cos(rad));
         int y1 = pivotY + (int) Math.round((radius - tickLen) * Math.sin(rad));
         int x2 = pivotX + (int) Math.round(radius * Math.cos(rad));
         int y2 = pivotY + (int) Math.round(radius * Math.sin(rad));
         g2.drawLine(x1, y1, x2, y2);

         if (isMajor) {
             String lbl = "+" + db;
             g2.setFont(new Font("SansSerif", Font.BOLD, 9));
             FontMetrics fm = g2.getFontMetrics();
             int lx = pivotX + (int) Math.round((radius - 22) * Math.cos(rad));
             int ly = pivotY + (int) Math.round((radius - 22) * Math.sin(rad));
             g2.drawString(lbl, lx - fm.stringWidth(lbl) / 2, ly + fm.getAscent() / 2 - 1);
         }
     }

     // "S" and "dB" Corner Scale Indicators
     g2.setFont(new Font("SansSerif", Font.BOLD, 11));
     g2.setColor(Color.BLACK);
     double leftLegendRad = Math.toRadians(START_ANGLE_DEG - 6.0);
     g2.drawString("S",
             pivotX + (int) Math.round((radius - 6) * Math.cos(leftLegendRad)) - 6,
             pivotY + (int) Math.round((radius - 6) * Math.sin(leftLegendRad)) + 4);

     g2.setColor(redZoneColor);
     double rightLegendRad = Math.toRadians(END_ANGLE_DEG + 6.5);
     g2.drawString("dB",
             pivotX + (int) Math.round((radius - 6) * Math.cos(rightLegendRad)) - 4,
             pivotY + (int) Math.round((radius - 6) * Math.sin(rightLegendRad)) + 4);

     // 5. Title & Formatted S-Unit / dB Readout (drawn behind needle)
     g2.setColor(Color.BLACK);
     g2.setFont(new Font("SansSerif", Font.BOLD, 12));
     FontMetrics fmTitle = g2.getFontMetrics();
     g2.drawString(title, (w - fmTitle.stringWidth(title)) / 2, 15);

     g2.setFont(new Font("Monospaced", Font.BOLD, 12));
     String valText = String.format("%s (Pk %s)",
             formatSignalText(currentVal), formatSignalText(peakVal));
     FontMetrics fmVal = g2.getFontMetrics();
     g2.setColor(currentVal > 50.0 ? redZoneColor : new Color(20, 80, 20));
     g2.drawString(valText, (w - fmVal.stringWidth(valText)) / 2, h - 24);

     // 6. Draw Blue Peak-Hold Marker
     if (peakVal > 0.5) {
         double peakNorm = peakVal / 100.0;
         double peakRad = Math.toRadians(
                 START_ANGLE_DEG + peakNorm * (END_ANGLE_DEG - START_ANGLE_DEG));
         int px1 = pivotX + (int) Math.round((radius - 13) * Math.cos(peakRad));
         int py1 = pivotY + (int) Math.round((radius - 13) * Math.sin(peakRad));
         int px2 = pivotX + (int) Math.round((radius + 2) * Math.cos(peakRad));
         int py2 = pivotY + (int) Math.round((radius + 2) * Math.sin(peakRad));
         g2.setColor(new Color(30, 90, 200));
         g2.setStroke(new BasicStroke(2.5f));
         g2.drawLine(px1, py1, px2, py2);
     }

     // 7. Draw Live Needle & Pivot Cap
     double normVal = currentVal / 100.0;
     double needleRad = Math.toRadians(
             START_ANGLE_DEG + normVal * (END_ANGLE_DEG - START_ANGLE_DEG));
     int needleX = pivotX + (int) Math.round((radius - 4) * Math.cos(needleRad));
     int needleY = pivotY + (int) Math.round((radius - 4) * Math.sin(needleRad));

     g2.setColor(new Color(185, 0, 0));
     g2.setStroke(new BasicStroke(2.2f));
     g2.drawLine(pivotX, pivotY, needleX, needleY);

     g2.setColor(Color.BLACK);
     g2.fillOval(pivotX - 6, pivotY - 6, 12, 12);

     g2.dispose();
 }
}

// --- Main GUI Class ---
public class FLRigGuiControl extends JFrame {

    private static final String FLRIG_URL = "http://127.0.0.1:12345";
    private static final int POLL_INTERVAL_MS = 200;
    private static final long KEEP_ALIVE_INTERVAL_MS = 3L * 60L * 1000L; // 3 minutes

    private XmlRpcClient client;
    private final ScheduledExecutorService rpcExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "flrig-rpc-worker");
        t.setDaemon(true);
        return t;
    });

    // Status & VFO Controls
    private JLabel lblStatus;
    private LedIndicator ledConnection;
    private LedIndicator ledTxRx;
    private JToggleButton btnPtt;
    private JButton btnTune;
    private JCheckBox chkKeepAlive;

    private JComboBox<String> cmbVfoAb;
    private JTextField txtFrequency;
    private JComboBox<String> cmbMode;
    private JComboBox<String> cmbBandwidth;

    // FTDX10 DSP & Front-End Controls
    private JToggleButton btnDnr;
    private JSpinner spnDnrLevel;
    private JToggleButton btnNb;
    private JSpinner spnNbLevel;
    private JToggleButton btnDnf;
    private JComboBox<String> cmbPreamp;
    private JComboBox<String> cmbAtten;
    private JComboBox<String> cmbAgc;

    // Level Sliders
    private JSlider sldVolume;
    private JSlider sldRfGain;
    private JSlider sldPower;
    private JSlider sldMicGain;

    // Analog Meters
    private SMeter meterS;
    private AnalogMeter meterPwr;
    private AnalogMeter meterSwr;
    private AnalogMeter meterPaCurr;

    // State Tracking
    private volatile boolean isUpdatingFromCode = false;
    private final AtomicBoolean isTransmitting = new AtomicBoolean(false);
    private String lastLoadedMode = "";
    private boolean bwTableHasHeaderOffset = false;
    private int catSyncTick = 0;
    private long lastKeepAliveMs = System.currentTimeMillis();

    public FLRigGuiControl() {
        setTitle("G0FOZ Yaesu FTDX10 Control Panel (FLRig)");
        setSize(760, 860);
        setMinimumSize(new Dimension(700, 800));
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        initXmlRpc();
        initComponents();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                rpcExecutor.shutdownNow();
            }
        });

        startPollingLoop();
    }

    private void initXmlRpc() {
        try {
            XmlRpcClientConfigImpl config = new XmlRpcClientConfigImpl();
            config.setServerURL(URI.create(FLRIG_URL).toURL());
            config.setConnectionTimeout(1200);
            config.setReplyTimeout(1500);
            client = new XmlRpcClient();
            client.setConfig(config);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void initComponents() {
        JPanel mainPanel = new JPanel();
        mainPanel.setLayout(new BoxLayout(mainPanel, BoxLayout.Y_AXIS));
        mainPanel.setBorder(new EmptyBorder(10, 12, 10, 12));

        // 1. Top Status, PTT & ATU Bar
        JPanel statusPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 4));
        statusPanel.setBorder(BorderFactory.createTitledBorder("Status & Transmit Control"));

        ledConnection = new LedIndicator("OFFLINE", Color.RED);
        ledTxRx = new LedIndicator("RX", Color.GREEN);

        lblStatus = new JLabel("Connecting to FLRig @ " + FLRIG_URL + "...");
        lblStatus.setFont(new Font("SansSerif", Font.PLAIN, 12));

        btnPtt = new JToggleButton("PTT (TX)");
        btnPtt.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnPtt.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                setPtt(btnPtt.isSelected());
            }
        });

        btnTune = new JButton("ATU Tune");
        btnTune.setToolTipText("Trigger FTDX10 antenna tuner cycle");
        btnTune.addActionListener(e -> triggerTune());

        chkKeepAlive = new JCheckBox("Keep-Alive (3m)", true);
        chkKeepAlive.setToolTipText("Nudges VFO +10 Hz and back in RX only to prevent idle sleep");

        statusPanel.add(ledConnection);
        statusPanel.add(ledTxRx);
        statusPanel.add(btnPtt);
        statusPanel.add(btnTune);
        statusPanel.add(chkKeepAlive);
        statusPanel.add(lblStatus);
        mainPanel.add(statusPanel);

        mainPanel.add(Box.createVerticalStrut(4));

        // 2. VFO, Mode & Dynamic Bandwidth Panel
        JPanel vfoContainer = new JPanel(new GridLayout(2, 1, 0, 4));
        vfoContainer.setBorder(BorderFactory.createTitledBorder("VFO, Mode & IF Filter Bandwidth"));

        JPanel freqRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        cmbVfoAb = new JComboBox<>(new String[]{"A", "B"});
        cmbVfoAb.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                setVfoAb((String) cmbVfoAb.getSelectedItem());
            }
        });

        txtFrequency = new JTextField("14074000", 10);
        txtFrequency.setFont(new Font("Monospaced", Font.BOLD, 16));
        txtFrequency.addActionListener(e -> setFrequency(txtFrequency.getText().trim()));

        JButton btnSetFreq = new JButton("Set Hz");
        btnSetFreq.addActionListener(e -> setFrequency(txtFrequency.getText().trim()));

        JButton btnStepDown1k = new JButton("-1 kHz");
        btnStepDown1k.addActionListener(e -> nudgeFrequency(-1000));
        JButton btnStepDown100 = new JButton("-100 Hz");
        btnStepDown100.addActionListener(e -> nudgeFrequency(-100));
        JButton btnStepUp100 = new JButton("+100 Hz");
        btnStepUp100.addActionListener(e -> nudgeFrequency(100));
        JButton btnStepUp1k = new JButton("+1 kHz");
        btnStepUp1k.addActionListener(e -> nudgeFrequency(1000));

        freqRow.add(new JLabel("VFO:"));
        freqRow.add(cmbVfoAb);
        freqRow.add(new JLabel("Hz:"));
        freqRow.add(txtFrequency);
        freqRow.add(btnSetFreq);
        freqRow.add(btnStepDown1k);
        freqRow.add(btnStepDown100);
        freqRow.add(btnStepUp100);
        freqRow.add(btnStepUp1k);

        JPanel modeBwRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        String[] defaultModes = {"LSB", "USB", "CW-U", "CW-L", "AM", "FM", "DATA-U", "DATA-L", "RTTY-L", "RTTY-U"};
        cmbMode = new JComboBox<>(defaultModes);
        cmbMode.addActionListener(e -> {
            if (!isUpdatingFromCode && cmbMode.getSelectedItem() != null) {
                setMode((String) cmbMode.getSelectedItem());
            }
        });

        String[] defaultBws = {"500", "1200", "1800", "2400", "3000"};
        cmbBandwidth = new JComboBox<>(defaultBws);
        cmbBandwidth.setPreferredSize(new Dimension(110, 26));
        cmbBandwidth.addActionListener(e -> {
            if (!isUpdatingFromCode && cmbBandwidth.getSelectedItem() != null) {
                setBandwidthSelection(cmbBandwidth.getSelectedIndex(), (String) cmbBandwidth.getSelectedItem());
            }
        });

        modeBwRow.add(new JLabel("Mode:"));
        modeBwRow.add(cmbMode);
        modeBwRow.add(new JLabel("IF Bandwidth:"));
        modeBwRow.add(cmbBandwidth);

        // Quick Band Presets
        modeBwRow.add(new JLabel("Band:"));
        String[][] bands = {
                {"80m", "3573000"}, {"40m", "7074000"}, {"20m", "14074000"},
                {"15m", "21074000"}, {"10m", "28074000"}
        };
        for (String[] b : bands) {
            JButton btnBand = new JButton(b[0]);
            btnBand.setMargin(new Insets(2, 6, 2, 6));
            btnBand.addActionListener(e -> setFrequency(b[1]));
            modeBwRow.add(btnBand);
        }

        vfoContainer.add(freqRow);
        vfoContainer.add(modeBwRow);
        mainPanel.add(vfoContainer);

        mainPanel.add(Box.createVerticalStrut(4));

        // 3. FTDX10 DSP Noise Reduction & RF Front-End Panel (via FLRig CAT Passthrough)
        JPanel dspPanel = new JPanel(new GridLayout(2, 1, 0, 4));
        dspPanel.setBorder(BorderFactory.createTitledBorder("FTDX10 DSP Noise Reduction & Front-End"));

        JPanel nrRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        btnDnr = new JToggleButton("DNR");
        btnDnr.setToolTipText("FTDX10 Digital Noise Reduction (CAT NR0)");
        btnDnr.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                setFtdx10Dnr(btnDnr.isSelected(), (Integer) spnDnrLevel.getValue());
            }
        });

        spnDnrLevel = new JSpinner(new SpinnerNumberModel(3, 1, 15, 1));
        spnDnrLevel.setToolTipText("FTDX10 DNR Algorithm Level 1-15 (CAT RL0)");
        spnDnrLevel.addChangeListener(e -> {
            if (!isUpdatingFromCode) {
                setFtdx10DnrLevel((Integer) spnDnrLevel.getValue());
            }
        });

        btnNb = new JToggleButton("NB");
        btnNb.setToolTipText("Noise Blanker On/Off (CAT NB0)");
        btnNb.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                setFtdx10Nb(btnNb.isSelected(), (Integer) spnNbLevel.getValue());
            }
        });

        spnNbLevel = new JSpinner(new SpinnerNumberModel(5, 1, 10, 1));
        spnNbLevel.setToolTipText("Noise Blanker Level 1-10 (CAT NL0)");
        spnNbLevel.addChangeListener(e -> {
            if (!isUpdatingFromCode) {
                setFtdx10NbLevel((Integer) spnNbLevel.getValue());
            }
        });

        btnDnf = new JToggleButton("DNF (Auto Notch)");
        btnDnf.setToolTipText("Digital Notch Filter (CAT BC0)");
        btnDnf.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                sendCatAsync(btnDnf.isSelected() ? "BC01;" : "BC00;");
            }
        });

        nrRow.add(btnDnr);
        nrRow.add(new JLabel("DNR Lvl (1-15):"));
        nrRow.add(spnDnrLevel);
        nrRow.add(Box.createHorizontalStrut(8));
        nrRow.add(btnNb);
        nrRow.add(new JLabel("NB Lvl (1-10):"));
        nrRow.add(spnNbLevel);
        nrRow.add(Box.createHorizontalStrut(8));
        nrRow.add(btnDnf);

        JPanel feRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        cmbPreamp = new JComboBox<>(new String[]{"IPO (Bypass)", "AMP 1", "AMP 2"});
        cmbPreamp.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                int idx = cmbPreamp.getSelectedIndex();
                sendCatAsync(String.format("PA0%d;", Math.max(0, idx)));
            }
        });

        cmbAtten = new JComboBox<>(new String[]{"OFF (0 dB)", "6 dB", "12 dB", "18 dB"});
        cmbAtten.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                int idx = cmbAtten.getSelectedIndex();
                sendCatAsync(String.format("RA0%d;", Math.max(0, idx)));
            }
        });

        cmbAgc = new JComboBox<>(new String[]{"OFF", "FAST", "MID", "SLOW", "AUTO"});
        cmbAgc.setSelectedIndex(4);
        cmbAgc.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                int idx = cmbAgc.getSelectedIndex();
                sendCatAsync(String.format("GT0%d;", Math.max(0, idx)));
            }
        });

        feRow.add(new JLabel("Preamp/IPO:"));
        feRow.add(cmbPreamp);
        feRow.add(new JLabel("Attenuator:"));
        feRow.add(cmbAtten);
        feRow.add(new JLabel("AGC:"));
        feRow.add(cmbAgc);

        dspPanel.add(nrRow);
        dspPanel.add(feRow);
        mainPanel.add(dspPanel);

        mainPanel.add(Box.createVerticalStrut(4));

        // 4. Gain & Power Sliders (2x2 Grid: AF Vol, RF Gain, TX Power, Mic Gain)
        JPanel sliderPanel = new JPanel(new GridLayout(2, 2, 10, 6));

        sldVolume = createTitledSlider(sliderPanel, "AF Volume", 0, 100, 25, 25, 5,
                val -> executeAsync("rig.set_volume", val));

        sldRfGain = createTitledSlider(sliderPanel, "RF Gain", 0, 100, 100, 25, 5,
                val -> executeAsync("rig.set_rfgain", val));

        sldPower = createTitledSlider(sliderPanel, "TX Power (5-100 W)", 5, 100, 50, 25, 5,
                this::setPowerLevel);

        sldMicGain = createTitledSlider(sliderPanel, "Mic Gain", 0, 100, 35, 25, 5,
                val -> executeAsync("rig.set_micgain", val));

        mainPanel.add(sliderPanel);

        mainPanel.add(Box.createVerticalStrut(6));

        // 5. Analog Telemetry Meters (2x2 Grid)
        JPanel meterGrid = new JPanel(new GridLayout(2, 2, 10, 10));
        meterGrid.setBorder(BorderFactory.createTitledBorder("Live RX / TX Analog Telemetry (with Peak Hold)"));

        meterS = new SMeter("S-METER (RX)");
        meterPwr = new AnalogMeter("TX POWER", "W", 0, 110, 100);
        meterSwr = new AnalogMeter("SWR", ":1", 1.0, 5.0, 2.5);
        meterPaCurr = new AnalogMeter("PA CURRENT (Id)", "A", 0, 25, 20);

        meterGrid.add(meterS);
        meterGrid.add(meterPwr);
        meterGrid.add(meterSwr);
        meterGrid.add(meterPaCurr);

        mainPanel.add(meterGrid);

        getContentPane().add(new JScrollPane(mainPanel));
    }

    private interface SliderAction {
        void onValueSelected(int value);
    }

    private JSlider createTitledSlider(JPanel parent, String title, int min, int max, int initial,
                                       int majorTick, int minorTick, SliderAction action) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder(title));
        JSlider slider = new JSlider(min, max, initial);
        slider.setMajorTickSpacing(majorTick);
        slider.setMinorTickSpacing(minorTick);
        slider.setPaintTicks(true);
        slider.setPaintLabels(true);
        slider.addChangeListener(e -> {
            if (!slider.getValueIsAdjusting() && !isUpdatingFromCode) {
                action.onValueSelected(slider.getValue());
            }
        });
        panel.add(slider, BorderLayout.CENTER);
        parent.add(panel);
        return slider;
    }

    // --- XML-RPC & FTDX10 CAT Execution Helpers ---

    private Object execute(String method, Object... params) throws Exception {
        return client.execute(method, params);
    }

    private void executeAsync(String method, Object... params) {
        rpcExecutor.submit(() -> {
            try {
                execute(method, params);
            } catch (Exception e) {
                System.err.println("XML-RPC error [" + method + "]: " + e.getMessage());
            }
        });
    }

    private String sendCatSync(String catCommand) {
        try {
            Object resp = execute("rig.cat_string", catCommand);
            return resp != null ? resp.toString().trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private void sendCatAsync(String catCommand) {
        rpcExecutor.submit(() -> sendCatSync(catCommand));
    }

    // --- Transceiver Control Actions ---

    private void setFrequency(String freqHzStr) {
        rpcExecutor.submit(() -> {
            try {
                double freqHz = Double.parseDouble(freqHzStr.replace(",", "").trim());
                try {
                    execute("rig.set_vfo", freqHz);
                } catch (Exception ex) {
                    execute("main.set_frequency", freqHz);
                }
            } catch (Exception e) {
                System.err.println("Set Freq error: " + e.getMessage());
            }
        });
    }

    private void nudgeFrequency(double deltaHz) {
        rpcExecutor.submit(() -> {
            try {
                double current = Double.parseDouble(execute("rig.get_vfo").toString().trim());
                double target = Math.max(30000.0, current + deltaHz);
                execute("rig.set_vfo", target);
            } catch (Exception e) {
                System.err.println("Step Freq error: " + e.getMessage());
            }
        });
    }

    private void setVfoAb(String vfo) {
        if (vfo != null) {
            executeAsync("rig.set_AB", vfo);
        }
    }

    private void setMode(String mode) {
        rpcExecutor.submit(() -> {
            try {
                execute("rig.set_mode", mode);
                // Force bandwidth list refresh on next poll cycle
                lastLoadedMode = "";
            } catch (Exception e) {
                System.err.println("Set Mode error: " + e.getMessage());
            }
        });
    }

    private void setBandwidthSelection(int selectedIdx, String label) {
        rpcExecutor.submit(() -> {
            if (selectedIdx < 0 || label == null) return;
            try {
                // rig.set_bw expects the 0-based index into the rig's BW table
                execute("rig.set_bw", selectedIdx);
            } catch (Exception ex1) {
                try {
                    // Fallback: extract digits (Hz) and call rig.set_bandwidth
                    String digits = label.replaceAll("[^0-9]", "");
                    if (!digits.isEmpty()) {
                        execute("rig.set_bandwidth", Integer.parseInt(digits));
                    }
                } catch (Exception ex2) {
                    System.err.println("Set Bandwidth error: " + ex2.getMessage());
                }
            }
        });
    }

    private void setPowerLevel(int watts) {
        rpcExecutor.submit(() -> {
            int clamped = Math.max(5, Math.min(100, watts));
            try {
                execute("rig.set_power", clamped);
            } catch (Exception e) {
                // Direct FTDX10 CAT power fallback: PC005; to PC100;
                sendCatSync(String.format("PC%03d;", clamped));
            }
        });
    }

    private void setPtt(boolean tx) {
        rpcExecutor.submit(() -> {
            try {
                execute("rig.set_ptt", tx ? 1 : 0);
            } catch (Exception e) {
                System.err.println("PTT error: " + e.getMessage());
            }
        });
    }

    private void triggerTune() {
        rpcExecutor.submit(() -> {
            try {
                execute("rig.tune");
            } catch (Exception e) {
                // FTDX10 CAT ATU start tune command
                sendCatSync("AC002;");
            }
        });
    }

    private void setFtdx10Dnr(boolean enabled, int level) {
        rpcExecutor.submit(() -> {
            sendCatSync(enabled ? "NR01;" : "NR00;");
            if (enabled) {
                int clamped = Math.max(1, Math.min(15, level));
                sendCatSync(String.format("RL0%02d;", clamped));
            }
        });
    }

    private void setFtdx10DnrLevel(int level) {
        rpcExecutor.submit(() -> {
            int clamped = Math.max(1, Math.min(15, level));
            sendCatSync(String.format("RL0%02d;", clamped));
        });
    }

    private void setFtdx10Nb(boolean enabled, int level) {
        rpcExecutor.submit(() -> {
            sendCatSync(enabled ? "NB01;" : "NB00;");
            if (enabled) {
                int clamped = Math.max(1, Math.min(10, level));
                sendCatSync(String.format("NL0%03d;", clamped));
            }
        });
    }

    private void setFtdx10NbLevel(int level) {
        rpcExecutor.submit(() -> {
            int clamped = Math.max(1, Math.min(10, level));
            sendCatSync(String.format("NL0%03d;", clamped));
        });
    }

    // --- FTDX10 CAT Meter & Telemetry Parsers ---

    /**
     * Queries Yaesu FTDX10 RM (Read Meter) via FLRig CAT passthrough.
     * FTDX10 responds with "RM<p1><P2:3 digits><P3:3 digits>;" (e.g. "RM7095000;")
     * where P2 is 000..255.
     */
    private int readFtdx10RawMeter(int meterId) {
        String cmd = "RM" + meterId + ";";
        String resp = sendCatSync(cmd);
        String prefix = "RM" + meterId;
        int idx = resp.indexOf(prefix);
        if (idx >= 0 && resp.length() >= idx + 6) {
            String digits = resp.substring(idx + 3, idx + 6);
            try {
                return Integer.parseInt(digits);
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    private double readTxPowerWatts(boolean txActive) {
        double pwr = parseDoubleSafe(executeQuiet("rig.get_pwrmeter"), 0.0);
        Object scaleObj = executeQuiet("rig.get_pwrmeter_scale");
        if (scaleObj != null) {
            double scale = parseDoubleSafe(scaleObj, 1.0);
            if (scale > 0.0 && scale != 1.0 && pwr <= 100.0) {
                pwr = pwr * scale;
            }
        }
        if (txActive && pwr <= 0.1) {
            // Direct FTDX10 CAT RM5 (PO meter 0..255 -> 0..100+ W piecewise curve)
            int rawPo = readFtdx10RawMeter(5);
            if (rawPo > 0) {
                pwr = interpolateTable(rawPo,
                        new double[]{0, 32, 72, 120, 165, 220, 255},
                        new double[]{0, 5, 10, 25, 50, 100, 110});
            }
        }
        return txActive ? pwr : 0.0;
    }

    private double readTxSwr(boolean txActive) {
        if (!txActive) {
            return 1.0;
        }
        // 1. Try FLRig direct SWR method (uppercase rig.get_SWR)
        Object directSwr = executeQuiet("rig.get_SWR");
        if (directSwr != null) {
            double val = parseDoubleSafe(directSwr, 0.0);
            if (val >= 1.0 && val <= 20.0) {
                return val;
            }
        }

        // 2. Try FLRig 0..100 SWR meter deflection (rig.get_swrmeter)
        Object swrMeterObj = executeQuiet("rig.get_swrmeter");
        if (swrMeterObj != null) {
            double defl = parseDoubleSafe(swrMeterObj, 0.0);
            if (defl > 0.0) {
                return interpolateTable(defl,
                        new double[]{0, 12, 25, 42, 62, 85, 100},
                        new double[]{1.0, 1.15, 1.5, 2.0, 3.0, 4.5, 5.0});
            }
        }

        // 3. Direct FTDX10 CAT RM6; (0..255 SWR meter reading)
        int rawSwr = readFtdx10RawMeter(6);
        if (rawSwr >= 0) {
            return interpolateTable(rawSwr,
                    new double[]{0, 22, 48, 80, 128, 195, 255},
                    new double[]{1.0, 1.2, 1.5, 2.0, 3.0, 5.0, 5.0});
        }
        return 1.0;
    }

    private double readPaCurrentAmps(boolean txActive) {
        // Query FTDX10 RM7; (IDD PA Drain Current: 0..255 maps across 0..25 A meter)
        if (!txActive && (catSyncTick % 5 != 0)) {
            return 0.0;
        }
        int rawIdd = readFtdx10RawMeter(7);
        if (rawIdd >= 0) {
            return interpolateTable(rawIdd,
                    new double[]{0, 51, 102, 153, 204, 255},
                    new double[]{0.0, 5.0, 10.0, 15.0, 20.0, 25.0});
        }
        return 0.0;
    }

    private static double interpolateTable(double x, double[] xs, double[] ys) {
        if (x <= xs[0]) return ys[0];
        for (int i = 0; i < xs.length - 1; i++) {
            if (x <= xs[i + 1]) {
                double t = (x - xs[i]) / (xs[i + 1] - xs[i]);
                return ys[i] + t * (ys[i + 1] - ys[i]);
            }
        }
        return ys[ys.length - 1];
    }

    private Object executeQuiet(String method, Object... params) {
        try {
            return execute(method, params);
        } catch (Exception e) {
            return null;
        }
    }

    // --- Dynamic Mode & Bandwidth Table Extraction ---

    private List<String> fetchStringList(Object rpcResult, boolean stripHeaderIfNonNumeric) {
        List<String> list = new ArrayList<>();
        if (rpcResult instanceof Object[]) {
            Object[] outer = (Object[]) rpcResult;
            // rig.get_bws often returns Object[]{ Object[]{ "WIDTH", "50", "100", ... } }
            if (outer.length > 0 && outer[0] instanceof Object[]) {
                outer = (Object[]) outer[0];
            }
            for (int i = 0; i < outer.length; i++) {
                String item = outer[i] != null ? outer[i].toString().trim() : "";
                if (item.isEmpty()) continue;
                if (i == 0 && stripHeaderIfNonNumeric && !item.matches(".*\\d.*")) {
                    bwTableHasHeaderOffset = true;
                    continue;
                }
                list.add(item);
            }
        }
        return list;
    }

    private String extractActiveBandwidth(Object bwResult) {
        if (bwResult == null) return "";
        if (bwResult instanceof Object[]) {
            Object[] arr = (Object[]) bwResult;
            if (arr.length > 0 && arr[0] != null) {
                return arr[0].toString().trim();
            }
            return "";
        }
        return bwResult.toString().trim();
    }

    // --- Background Polling & Safe RX Keep-Alive Loop ---

    private void startPollingLoop() {
        rpcExecutor.scheduleWithFixedDelay(this::pollRigOnce, 100, POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void pollRigOnce() {
        try {
            String xcvrName = String.valueOf(execute("rig.get_xcvr"));
            int pttState = (int) parseDoubleSafe(execute("rig.get_ptt"), 0.0);
            boolean txActive = pttState > 0;
            isTransmitting.set(txActive);

            // Safe RX-only keep-alive nudge (+10 Hz and restore)
            long now = System.currentTimeMillis();
            if (!txActive && chkKeepAlive.isSelected() && (now - lastKeepAliveMs) >= KEEP_ALIVE_INTERVAL_MS) {
                lastKeepAliveMs = now;
                runKeepAliveNudge();
            }

            // High-priority Telemetry Meters
            double sMeter = txActive ? 0.0 : parseDoubleSafe(executeQuiet("rig.get_smeter"), 0.0);
            double pwrWatts = readTxPowerWatts(txActive);
            double swrVal = readTxSwr(txActive);
            double paAmps = readPaCurrentAmps(txActive);

            // VFO, Mode, Bandwidth & Gain Controls
            String currentFreq = String.valueOf(execute("rig.get_vfo")).trim();
            String vfoAb = String.valueOf(executeQuiet("rig.get_AB")).trim();
            String currentMode = String.valueOf(execute("rig.get_mode")).trim();

            List<String> modesToLoad = null;
            List<String> bwsToLoad = null;
            if (!currentMode.equals(lastLoadedMode)) {
                modesToLoad = fetchStringList(executeQuiet("rig.get_modes"), false);
                bwTableHasHeaderOffset = false;
                bwsToLoad = fetchStringList(executeQuiet("rig.get_bws"), true);
                lastLoadedMode = currentMode;
            }

            String currentBw = extractActiveBandwidth(executeQuiet("rig.get_bw"));
            int volume = (int) parseDoubleSafe(executeQuiet("rig.get_volume"), sldVolume.getValue());
            int rfGain = (int) parseDoubleSafe(executeQuiet("rig.get_rfgain"), sldRfGain.getValue());
            int txPwrSetting = (int) parseDoubleSafe(executeQuiet("rig.get_power"), sldPower.getValue());
            int micGain = (int) parseDoubleSafe(executeQuiet("rig.get_micgain"), sldMicGain.getValue());

            // Periodically sync FTDX10 DSP / Front-End CAT states in RX (every ~2 seconds)
            catSyncTick++;
            Boolean dnrOn = null;
            Integer dnrLvl = null;
            Boolean nbOn = null;
            Integer nbLvl = null;
            Boolean dnfOn = null;
            Integer preampIdx = null;
            Integer attenIdx = null;
            Integer agcIdx = null;

            if (!txActive && (catSyncTick % 10 == 1)) {
                String nrResp = sendCatSync("NR0;");
                if (nrResp.startsWith("NR0") && nrResp.length() >= 4) {
                    dnrOn = nrResp.charAt(3) == '1';
                }
                String rlResp = sendCatSync("RL0;");
                if (rlResp.startsWith("RL0") && rlResp.length() >= 5) {
                    dnrLvl = parseIntSafe(rlResp.substring(3, 5), -1);
                }
                String nbResp = sendCatSync("NB0;");
                if (nbResp.startsWith("NB0") && nbResp.length() >= 4) {
                    nbOn = nbResp.charAt(3) == '1';
                }
                String nlResp = sendCatSync("NL0;");
                if (nlResp.startsWith("NL0") && nlResp.length() >= 6) {
                    nbLvl = parseIntSafe(nlResp.substring(3, 6), -1);
                }
                String bcResp = sendCatSync("BC0;");
                if (bcResp.startsWith("BC0") && bcResp.length() >= 4) {
                    dnfOn = bcResp.charAt(3) == '1';
                }
                String paResp = sendCatSync("PA0;");
                if (paResp.startsWith("PA0") && paResp.length() >= 4) {
                    preampIdx = parseIntSafe(paResp.substring(3, 4), -1);
                }
                String raResp = sendCatSync("RA0;");
                if (raResp.startsWith("RA0") && raResp.length() >= 4) {
                    attenIdx = parseIntSafe(raResp.substring(3, 4), -1);
                }
                String gtResp = sendCatSync("GT0;");
                if (gtResp.startsWith("GT0") && gtResp.length() >= 4) {
                    agcIdx = parseIntSafe(gtResp.substring(3, 4), -1);
                }
            }

            final List<String> finalModes = modesToLoad;
            final List<String> finalBws = bwsToLoad;
            final Boolean fDnrOn = dnrOn;
            final Integer fDnrLvl = dnrLvl;
            final Boolean fNbOn = nbOn;
            final Integer fNbLvl = nbLvl;
            final Boolean fDnfOn = dnfOn;
            final Integer fPreamp = preampIdx;
            final Integer fAtten = attenIdx;
            final Integer fAgc = agcIdx;

            SwingUtilities.invokeLater(() -> {
                ledConnection.setState("ONLINE", new Color(0, 170, 0));
                lblStatus.setText("Rig: " + xcvrName + (bwTableHasHeaderOffset ? "" : ""));

                if (txActive) {
                    ledTxRx.setState("TX", Color.RED);
                } else {
                    ledTxRx.setState("RX", new Color(0, 170, 0));
                }

                isUpdatingFromCode = true;
                try {
                    btnPtt.setSelected(txActive);

                    if ("A".equals(vfoAb) || "B".equals(vfoAb)) {
                        cmbVfoAb.setSelectedItem(vfoAb);
                    }

                    if (!txtFrequency.hasFocus()) {
                        // Format clean integer Hz if decimal .0 is returned
                        if (currentFreq.endsWith(".0")) {
                            txtFrequency.setText(currentFreq.substring(0, currentFreq.length() - 2));
                        } else {
                            txtFrequency.setText(currentFreq);
                        }
                    }

                    if (finalModes != null && !finalModes.isEmpty()) {
                        cmbMode.removeAllItems();
                        for (String m : finalModes) cmbMode.addItem(m);
                    }
                    cmbMode.setSelectedItem(currentMode);

                    if (finalBws != null && !finalBws.isEmpty()) {
                        cmbBandwidth.removeAllItems();
                        for (String bw : finalBws) cmbBandwidth.addItem(bw);
                    }
                    if (!currentBw.isEmpty()) {
                        cmbBandwidth.setSelectedItem(currentBw);
                    }

                    if (!sldVolume.getValueIsAdjusting()) sldVolume.setValue(volume);
                    if (!sldRfGain.getValueIsAdjusting()) sldRfGain.setValue(rfGain);
                    if (!sldPower.getValueIsAdjusting() && txPwrSetting >= 5) sldPower.setValue(txPwrSetting);
                    if (!sldMicGain.getValueIsAdjusting()) sldMicGain.setValue(micGain);

                    if (fDnrOn != null) btnDnr.setSelected(fDnrOn);
                    if (fDnrLvl != null && fDnrLvl >= 1 && fDnrLvl <= 15) spnDnrLevel.setValue(fDnrLvl);
                    if (fNbOn != null) btnNb.setSelected(fNbOn);
                    if (fNbLvl != null && fNbLvl >= 1 && fNbLvl <= 10) spnNbLevel.setValue(fNbLvl);
                    if (fDnfOn != null) btnDnf.setSelected(fDnfOn);
                    if (fPreamp != null && fPreamp >= 0 && fPreamp < cmbPreamp.getItemCount()) {
                        cmbPreamp.setSelectedIndex(fPreamp);
                    }
                    if (fAtten != null && fAtten >= 0 && fAtten < cmbAtten.getItemCount()) {
                        cmbAtten.setSelectedIndex(fAtten);
                    }
                    if (fAgc != null && fAgc >= 0 && fAgc < cmbAgc.getItemCount()) {
                        cmbAgc.setSelectedIndex(fAgc);
                    }
                } finally {
                    isUpdatingFromCode = false;
                }

                // Update Meters
                meterS.setValue(sMeter);
                meterPwr.setValue(pwrWatts);
                meterSwr.setValue(swrVal);
                meterPaCurr.setValue(paAmps);
            });

        } catch (Exception ex) {
            SwingUtilities.invokeLater(() -> {
                ledConnection.setState("OFFLINE", Color.RED);
                lblStatus.setText("FLRig Disconnected (" + ex.getMessage() + ")");
            });
        }
    }

    private void runKeepAliveNudge() {
        try {
            double currentFreq = Double.parseDouble(execute("rig.get_vfo").toString().trim());
            execute("rig.set_vfo", currentFreq + 10.0);
            Thread.sleep(350);
            if (!isTransmitting.get()) {
                execute("rig.set_vfo", currentFreq);
            }
        } catch (Exception ex) {
            System.err.println("Keep-alive nudge skipped: " + ex.getMessage());
        }
    }

    private static double parseDoubleSafe(Object val, double fallback) {
        if (val == null) return fallback;
        try {
            return Double.parseDouble(val.toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int parseIntSafe(String val, int fallback) {
        try {
            return Integer.parseInt(val.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new FLRigGuiControl().setVisible(true));
    }
}
