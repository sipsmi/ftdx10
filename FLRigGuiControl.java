/*
 * ============================================================================
 *  G0FOZ Yaesu FTDX10 Control Panel (FLRig XML-RPC & CAT Client)
 * ============================================================================
 *  Copyleft (C) 2026 Simon P Smith (G0FOZ)
 *  All Wrongs Reserved.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program. If not, see <https://www.gnu.org/licenses/>.
 * ============================================================================
 */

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

/**
 * Custom lightweight Swing status indicator mimicking a physical panel LED
 * paired with a bold text status label (e.g., ONLINE/OFFLINE or RX/TX).
 *
 * <p>Uses antialiased Java 2D vector drawing so it scales cleanly without
 * external image assets.</p>
 *
 * @author Simon P Smith (G0FOZ)
 */
class LedIndicator extends JPanel {
    /** Text displayed immediately to the right of the circular LED bezel. */
    private String label;

    /** Current fill color representing the active state of the indicator. */
    private Color color;

    /**
     * Constructs a new LED status indicator with an initial label and color.
     *
     * @param label initial status string (e.g., "OFFLINE", "RX")
     * @param color initial LED color (e.g., {@link Color#RED}, {@link Color#GREEN})
     */
    public LedIndicator(String label, Color color) {
        this.label = label;
        this.color = color;
        setPreferredSize(new Dimension(92, 26));
        setOpaque(false);
    }

    /**
     * Updates the indicator's text and LED color, scheduling an asynchronous UI repaint.
     * Should be invoked from the Swing Event Dispatch Thread (EDT).
     *
     * @param label updated text label
     * @param color updated fill color for the LED lamp
     */
    public void setState(String label, Color color) {
        this.label = label;
        this.color = color;
        repaint();
    }

    /**
     * Renders the antialiased circular LED lamp, dark bezel outline, and status text.
     *
     * @param g the {@link Graphics} context provided by Swing
     */
    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // Draw illuminated LED body and dark gray outer bezel ring
        g2.setColor(color);
        g2.fillOval(4, 5, 16, 16);
        g2.setColor(Color.DARK_GRAY);
        g2.drawOval(4, 5, 16, 16);

        // Draw adjacent status string
        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(Color.BLACK);
        g2.drawString(label, 26, 18);

        g2.dispose();
    }
}

/**
 * Custom classic analog panel meter component featuring:
 * <ul>
 *   <li>A 90-degree sweep arc scale with auto-formatted tick labels.</li>
 *   <li>A configurable high-value redline warning zone arc.</li>
 *   <li>Automatic peak-hold tracking with timed retention and smooth decay.</li>
 *   <li>A digital live/peak alphanumeric readout beneath the scale.</li>
 * </ul>
 *
 * <p>Designed for transmitter telemetry metrics such as RF Output Power (Watts),
 * Standing Wave Ratio (SWR), and Final PA Drain Current (Id Amps).</p>
 *
 * @author Simon P Smith (G0FOZ)
 */
class AnalogMeter extends JPanel {
    /** Header title rendered at the top center of the meter face. */
    private final String title;

    /** Engineering unit suffix (e.g., "W", ":1", "A") appended to digital readouts. */
    private final String unit;

    /** Minimum scale value corresponding to full left needle deflection (-135 deg). */
    private final double minVal;

    /** Maximum scale value corresponding to full right needle deflection (-45 deg). */
    private final double maxVal;

    /** Threshold value above which the redline warning arc and red readout text activate. */
    private final double warnStartVal;

    /** Instantaneous clamped reading currently displayed by the primary red needle. */
    private double currentVal;

    /** Held peak reading displayed by the secondary blue tick marker on the scale arc. */
    private double peakVal;

    /** System epoch timestamp (ms) recording when the current peak value was captured. */
    private long peakTimestampMs;

    /** Duration in milliseconds to hold a new peak value before gradual decay begins. */
    private static final long PEAK_HOLD_MS = 1800;

    /**
     * Constructs a linear-scale analog panel meter.
     *
     * @param title        meter title displayed on the faceplate
     * @param unit         measurement unit string
     * @param minVal       lower bound of the scale
     * @param maxVal       upper bound of the scale
     * @param warnStartVal value where the red warning arc begins (set &lt;= minVal or &gt;= maxVal to disable)
     */
    public AnalogMeter(String title, String unit, double minVal, double maxVal, double warnStartVal) {
        this.title = title;
        this.unit = unit;
        this.minVal = minVal;
        this.maxVal = maxVal;
        this.warnStartVal = warnStartVal;
        this.currentVal = minVal;
        this.peakVal = minVal;
        setPreferredSize(new Dimension(245, 145));
        // Warm vintage cream/ivory meter faceplate background
        setBackground(new Color(245, 243, 235));
        setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY, 2));
    }

    /**
     * Updates the live meter reading, recalculates peak-hold state or decay, and triggers a repaint.
     *
     * <p>If the incoming value equals or exceeds the stored peak—or if the {@link #PEAK_HOLD_MS}
     * window has expired—the peak marker updates/decays accordingly. Decay drops at 1.5% of full
     * scale per poll cycle once the hold timer elapses.</p>
     *
     * @param value raw engineering value to display (automatically clamped to [minVal, maxVal])
     */
    public void setValue(double value) {
        double clamped = Math.min(Math.max(value, minVal), maxVal);
        long now = System.currentTimeMillis();
        if (clamped >= peakVal || (now - peakTimestampMs) > PEAK_HOLD_MS) {
            peakVal = clamped;
            peakTimestampMs = now;
        } else {
            // Gentle decay during the hold window when values recede
            peakVal = Math.max(clamped, peakVal - (maxVal - minVal) * 0.015);
        }
        this.currentVal = clamped;
        repaint();
    }

    /**
     * Immediately resets the peak-hold marker down to the current instantaneous reading.
     */
    public void resetPeak() {
        this.peakVal = this.currentVal;
        repaint();
    }

    /**
     * Renders the meter scale arc, warning zone, graduated ticks, peak marker,
     * live needle, pivot cap, and digital text summary.
     *
     * <p>Coordinate note: Java AWT {@code drawArc} uses 0 degrees at 3 o'clock increasing
     * counter-clockwise (so 45..135 deg spans top-right to top-left), whereas trigonometric
     * {@code Math.cos/sin} in screen coordinates (Y-down) maps -135 deg to top-left and
     * -45 deg to top-right.</p>
     *
     * @param g the {@link Graphics} context
     */
    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();

        // Needle pivot origin near bottom-center of faceplate
        int pivotX = w / 2;
        int pivotY = h - 18;
        int radius = (int) (Math.min(w, h) * 0.76);

        double startAngle = -135.0;
        double endAngle = -45.0;

        // 1. Draw Main Scale Arc (45 deg counter-clockwise through 90 deg = 135 deg)
        g2.setColor(Color.BLACK);
        g2.setStroke(new BasicStroke(2f));
        g2.drawArc(pivotX - radius, pivotY - radius, radius * 2, radius * 2, 45, 90);

        // 2. Draw Warning / Redline Arc Zone if configured within bounds
        if (warnStartVal > minVal && warnStartVal < maxVal) {
            double warnFrac = (warnStartVal - minVal) / (maxVal - minVal);
            int warnArcDeg = (int) Math.round((1.0 - warnFrac) * 90.0);
            g2.setColor(new Color(200, 40, 40));
            g2.setStroke(new BasicStroke(3.5f));
            g2.drawArc(pivotX - radius, pivotY - radius, radius * 2, radius * 2, 45, warnArcDeg);
        }

        // 3. Draw Graduated Ticks and Scale Numbers (6 major divisions across arc)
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
            // Use 1 decimal place for narrow ranges (e.g., SWR 1.0..5.0), integers for wide scales
            String lblStr = (maxVal - minVal <= 10)
                    ? String.format("%.1f", labelVal)
                    : String.format("%.0f", labelVal);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(lblStr, lx - fm.stringWidth(lblStr) / 2, ly + fm.getAscent() / 2 - 2);
        }

        // 4. Draw Peak-Hold Marker (Blue radial tick straddling the scale arc)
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

        // 5. Draw Live Red Pointer Needle
        double normVal = (currentVal - minVal) / (maxVal - minVal);
        double needleAngleDeg = startAngle + normVal * (endAngle - startAngle);
        double needleAngleRad = Math.toRadians(needleAngleDeg);

        int needleX = pivotX + (int) ((radius - 5) * Math.cos(needleAngleRad));
        int needleY = pivotY + (int) ((radius - 5) * Math.sin(needleAngleRad));

        g2.setColor(new Color(185, 0, 0));
        g2.setStroke(new BasicStroke(2.2f));
        g2.drawLine(pivotX, pivotY, needleX, needleY);

        // 6. Draw Needle Center Pivot Cap
        g2.setColor(Color.BLACK);
        g2.fillOval(pivotX - 6, pivotY - 6, 12, 12);

        // 7. Draw Title and Digital Live/Peak Readout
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

/**
 * Dedicated dual-zone Amateur Radio Signal Strength Meter (S-Meter).
 *
 * <p>Accurately models a traditional HF transceiver S-meter face calibrated to
 * FLRig's normalized {@code 0..100} S-meter telemetry scale:</p>
 * <ul>
 *   <li><b>0 to 50% deflection (Left half of arc):</b> Linearly spans {@code S0} to {@code S9}
 *       in black dual-rail graduations.</li>
 *   <li><b>50% to 100% deflection (Right half of arc):</b> Linearly spans {@code S9} to
 *       {@code S9+60dB} in bold crimson redline graduations.</li>
 * </ul>
 *
 * <p>Includes a blue peak-hold marker and a formatted IARU-style alphanumeric readout
 * (e.g., {@code S7.3 (Pk S9+10dB)}).</p>
 *
 * @author Simon P Smith (G0FOZ)
 */
class SMeter extends JPanel {
    /** Title label displayed at top center of the S-meter faceplate. */
    private final String title;

    /** Instantaneous FLRig S-meter reading in range [0.0, 100.0] (50.0 = S9, 100.0 = S9+60dB). */
    private double currentVal = 0.0;

    /** Peak-held FLRig S-meter reading in range [0.0, 100.0]. */
    private double peakVal = 0.0;

    /** Epoch timestamp (ms) when {@link #peakVal} was last pushed upward or reset. */
    private long peakTimestampMs = 0L;

    /** Peak retention time in milliseconds before decay. */
    private static final long PEAK_HOLD_MS = 1800L;

    /** Trigonometric angle (degrees) for S0 at full-left needle rest. */
    private static final double START_ANGLE_DEG = -138.0;

    /** Trigonometric angle (degrees) for S9 directly vertical at top-center. */
    @SuppressWarnings("unused")
    private static final double MID_ANGLE_DEG   = -90.0;

    /** Trigonometric angle (degrees) for S9+60dB at full-right deflection. */
    private static final double END_ANGLE_DEG   = -42.0;

    /**
     * Constructs an Amateur Radio S-Meter with the specified faceplate title.
     *
     * @param title header label (e.g., "S-METER (RX)")
     */
    public SMeter(String title) {
        this.title = title;
        setPreferredSize(new Dimension(245, 145));
        setBackground(new Color(245, 243, 235));
        setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY, 2));
    }

    /**
     * Updates the S-meter deflection from FLRig's {@code rig.get_smeter} value (0..100),
     * manages peak-hold/decay state, and schedules a repaint.
     *
     * @param flrigSmeterVal raw S-meter percentage returned by FLRig (clamped to 0.0..100.0)
     */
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

    /**
     * Converts a normalized FLRig 0..100 S-meter value into standard amateur radio
     * signal report notation ({@code S0}..{@code S9} or {@code S9+XXdB}).
     *
     * @param val normalized FLRig signal value (0.0 to 100.0)
     * @return formatted human-readable signal string (e.g., {@code "S5.4"} or {@code "S9+20dB"})
     */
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

    /**
     * Paints the split S-unit / +dB analog scale, double inner rail, corner legends,
     * digital readout, blue peak marker, and live red needle.
     *
     * @param g the {@link Graphics} context
     */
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

        // Subtle inner scale rail for classic analog transceiver styling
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

            boolean isMajor = (s % 2 == 1); // Number odd S-units: 1, 3, 5, 7, 9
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

        // "S" and "dB" Corner Scale End Legends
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

        // 5. Title & Formatted S-Unit / dB Readout (drawn prior to needle so needle sweeps cleanly over text)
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

/**
 * Primary Swing desktop control surface and live analog telemetry dashboard for a
 * <b>Yaesu FTDX10</b> HF/50 MHz transceiver connected via <b>FLRig</b> XML-RPC.
 *
 * <h3>Architecture &amp; Key Capabilities</h3>
 * <ul>
 *   <li><b>Single-Threaded Non-Blocking RPC Queue:</b> All XML-RPC requests and Yaesu CAT
 *       passthrough commands execute sequentially on a dedicated background daemon thread
 *       ({@link #rpcExecutor}). This prevents Swing UI freezes and avoids serial-port CAT
 *       collisions inside FLRig.</li>
 *   <li><b>Feedback-Loop Suppression:</b> Uses an EDT-guarded {@link #isUpdatingFromCode}
 *       flag alongside focus/drag checks ({@code hasFocus()}, {@code getValueIsAdjusting()})
 *       so background polling updates never re-trigger outbound RPC commands while the
 *       operator is actively tuning or dragging sliders.</li>
 *   <li><b>Hybrid XML-RPC + Yaesu CAT Passthrough:</b> Uses standard FLRig XML-RPC methods
 *       for VFO, Mode, Bandwidth, PTT, and Gain levels, while leveraging {@code rig.cat_string}
 *       for Yaesu FTDX10 hardware-specific features (DNR 1-15, NB 1-10, DNF Auto-Notch,
 *       IPO/AMP1/AMP2, RF Attenuator, AGC timing, and raw {@code RM} PA Drain Current / fallback
 *       Power &amp; SWR telemetry).</li>
 *   <li><b>RX-Safe Keep-Alive:</b> Optional periodic 3-minute VFO micro-nudge (+10 Hz and back,
 *       strictly gated to RX mode) to prevent rig/USB interface idle auto-power-off timers.</li>
 * </ul>
 *
 * <h3>Dependencies</h3>
 * Requires Apache XML-RPC Client ({@code org.apache.xmlrpc:xmlrpc-client:3.1.3} and
 * {@code xmlrpc-common}, {@code ws-commons-util}) on the classpath, plus a running
 * FLRig instance listening on {@code 127.0.0.1:12345}.
 *
 * @author Simon P Smith (G0FOZ)
 * @version 1.0 (2026)
 */
public class FLRigGuiControl extends JFrame {

    /** Default local endpoint where FLRig exposes its XML-RPC server. */
    private static final String FLRIG_URL = "http://127.0.0.1:12345";

    /** Delay in milliseconds between consecutive background telemetry poll cycles (~5 Hz). */
    private static final int POLL_INTERVAL_MS = 200;

    /** Interval in milliseconds (3 minutes) between RX-only VFO keep-alive nudges. */
    private static final long KEEP_ALIVE_INTERVAL_MS = 3L * 60L * 1000L;

    /** Apache XML-RPC client configured with short connection/reply timeouts for localhost use. */
    private XmlRpcClient client;

    /**
     * Dedicated single-thread executor that serializes both periodic polling and user-initiated
     * rig commands, guaranteeing strictly ordered access to FLRig's CAT serial pipeline.
     */
    private final ScheduledExecutorService rpcExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "flrig-rpc-worker");
        t.setDaemon(true);
        return t;
    });

    // --- Status & Transmit Bar Widgets ---
    private JLabel lblStatus;
    private LedIndicator ledConnection;
    private LedIndicator ledTxRx;
    private JToggleButton btnPtt;
    private JButton btnTune;
    private JCheckBox chkKeepAlive;

    // --- VFO, Mode & IF Filter Widgets ---
    private JComboBox<String> cmbVfoAb;
    private JTextField txtFrequency;
    private JComboBox<String> cmbMode;
    private JComboBox<String> cmbBandwidth;

    // --- FTDX10 DSP & RF Front-End Widgets ---
    private JToggleButton btnDnr;
    private JSpinner spnDnrLevel;
    private JToggleButton btnNb;
    private JSpinner spnNbLevel;
    private JToggleButton btnDnf;
    private JComboBox<String> cmbPreamp;
    private JComboBox<String> cmbAtten;
    private JComboBox<String> cmbAgc;

    // --- Audio / RF / TX Gain Sliders ---
    private JSlider sldVolume;
    private JSlider sldRfGain;
    private JSlider sldPower;
    private JSlider sldMicGain;

    // --- Custom Analog Telemetry Meters ---
    private SMeter meterS;
    private AnalogMeter meterPwr;
    private AnalogMeter meterSwr;
    private AnalogMeter meterPaCurr;

    // --- Internal Synchronization & State Tracking ---

    /**
     * Guard flag set to {@code true} on the EDT while programmatic poll updates are mutating
     * Swing models, preventing ActionListeners/ChangeListeners from echoing commands back to FLRig.
     */
    private volatile boolean isUpdatingFromCode = false;

    /** Thread-safe flag tracking whether the transceiver is currently keyed in TX. */
    private final AtomicBoolean isTransmitting = new AtomicBoolean(false);

    /** Caches the last mode whose dynamic bandwidth table was loaded from FLRig. */
    private String lastLoadedMode = "";

    /**
     * Tracks whether {@code rig.get_bws} included a non-numeric header element (such as "WIDTH")
     * at index 0 that was stripped when populating {@link #cmbBandwidth}.
     */
    private boolean bwTableHasHeaderOffset = false;

    /** Monotonic poll cycle counter used to decimate lower-priority direct CAT queries. */
    private int catSyncTick = 0;

    /** Timestamp (ms) of the last executed RX keep-alive VFO nudge. */
    private long lastKeepAliveMs = System.currentTimeMillis();

    /**
     * Constructs the main FTDX10 control frame, configures the XML-RPC client, builds
     * all Swing sub-panels, registers clean shutdown hooks, and starts the 200 ms poll loop.
     */
    public FLRigGuiControl() {
        setTitle("G0FOZ Yaesu FTDX10 Control Panel (FLRig)");
        setSize(760, 860);
        setMinimumSize(new Dimension(700, 800));
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        initXmlRpc();
        initComponents();

        // Ensure background executor terminates cleanly when window closes
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                rpcExecutor.shutdownNow();
            }
        });

        startPollingLoop();
    }

    /**
     * Initializes the Apache {@link XmlRpcClient} targeting {@link #FLRIG_URL}
     * with tight timeouts (1.2s connect, 1.5s reply) so a closed FLRig process
     * fails fast and transitions the UI cleanly to OFFLINE state.
     */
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

    /**
     * Builds and lays out the five primary vertical sections of the control panel:
     * <ol>
     *   <li>Status LEDs, PTT toggle, ATU Tune trigger, and RX Keep-Alive checkbox.</li>
     *   <li>VFO A/B selector, Hz frequency entry, step nudge buttons, Mode, IF Bandwidth, and FT8 quick-band presets.</li>
     *   <li>Yaesu FTDX10 DSP (DNR, NB, DNF) and RF Front-End (IPO/Preamp, Attenuator, AGC) controls.</li>
     *   <li>2x2 Gain &amp; Power sliders (AF Volume, RF Gain, TX Power, Mic Gain).</li>
     *   <li>2x2 Live Analog Telemetry meters (S-Meter, TX Power, SWR, PA Drain Current).</li>
     * </ol>
     */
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
        btnTune.setToolTipText("Trigger FTDX10 internal antenna tuner cycle");
        btnTune.addActionListener(e -> triggerTune());

        chkKeepAlive = new JCheckBox("Keep-Alive (3m)", true);
        chkKeepAlive.setToolTipText("Nudges VFO +10 Hz and back in RX only to prevent idle auto-power-off");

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

        // Quick HF Band Presets (standard FT8 dial frequencies in Hz)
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
        btnDnr.setToolTipText("FTDX10 Digital Noise Reduction On/Off (Yaesu CAT: NR00; / NR01;)");
        btnDnr.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                setFtdx10Dnr(btnDnr.isSelected(), (Integer) spnDnrLevel.getValue());
            }
        });

        spnDnrLevel = new JSpinner(new SpinnerNumberModel(3, 1, 15, 1));
        spnDnrLevel.setToolTipText("FTDX10 DNR Algorithm Level 1-15 (Yaesu CAT: RL001;..RL015;)");
        spnDnrLevel.addChangeListener(e -> {
            if (!isUpdatingFromCode) {
                setFtdx10DnrLevel((Integer) spnDnrLevel.getValue());
            }
        });

        btnNb = new JToggleButton("NB");
        btnNb.setToolTipText("IF Noise Blanker On/Off (Yaesu CAT: NB00; / NB01;)");
        btnNb.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                setFtdx10Nb(btnNb.isSelected(), (Integer) spnNbLevel.getValue());
            }
        });

        spnNbLevel = new JSpinner(new SpinnerNumberModel(5, 1, 10, 1));
        spnNbLevel.setToolTipText("Noise Blanker Level 1-10 (Yaesu CAT: NL0001;..NL0010;)");
        spnNbLevel.addChangeListener(e -> {
            if (!isUpdatingFromCode) {
                setFtdx10NbLevel((Integer) spnNbLevel.getValue());
            }
        });

        btnDnf = new JToggleButton("DNF (Auto Notch)");
        btnDnf.setToolTipText("Digital Auto-Notch Filter (Yaesu CAT: BC00; / BC01;)");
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
        // Yaesu CAT PA0x: 0 = IPO (Intercept Point Optimization direct), 1 = AMP1, 2 = AMP2
        cmbPreamp = new JComboBox<>(new String[]{"IPO (Bypass)", "AMP 1", "AMP 2"});
        cmbPreamp.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                int idx = cmbPreamp.getSelectedIndex();
                sendCatAsync(String.format("PA0%d;", Math.max(0, idx)));
            }
        });

        // Yaesu CAT RA0x: 0 = OFF, 1 = 6dB, 2 = 12dB, 3 = 18dB
        cmbAtten = new JComboBox<>(new String[]{"OFF (0 dB)", "6 dB", "12 dB", "18 dB"});
        cmbAtten.addActionListener(e -> {
            if (!isUpdatingFromCode) {
                int idx = cmbAtten.getSelectedIndex();
                sendCatAsync(String.format("RA0%d;", Math.max(0, idx)));
            }
        });

        // Yaesu CAT GT0x: 0 = OFF, 1 = FAST, 2 = MID, 3 = SLOW, 4 = AUTO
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

    /**
     * Functional callback interface invoked when the operator finishes dragging a gain/power slider.
     */
    @FunctionalInterface
    private interface SliderAction {
        /**
         * Called once the slider settles on a new user-selected integer value.
         *
         * @param value final slider position
         */
        void onValueSelected(int value);
    }

    /**
     * Factory helper that wraps a configured {@link JSlider} inside a titled border panel,
     * attaches a drag-complete listener that ignores programmatic poll updates, and adds it
     * to the supplied parent container.
     *
     * @param parent    grid panel to receive the titled slider box
     * @param title     border title text
     * @param min       minimum slider value
     * @param max       maximum slider value
     * @param initial   default startup slider value
     * @param majorTick interval for labeled major tick marks
     * @param minorTick interval for unlabeled minor tick marks
     * @param action    callback executed when user releases the slider thumb
     * @return the constructed {@link JSlider} instance
     */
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

    // =========================================================================
    //  XML-RPC & Yaesu FTDX10 CAT Execution Helpers
    // =========================================================================

    /**
     * Synchronously executes an FLRig XML-RPC method call.
     * Must only be called from {@link #rpcExecutor}, never directly on the Swing EDT.
     *
     * @param method FLRig XML-RPC method name (e.g., {@code "rig.get_vfo"})
     * @param params optional method parameters
     * @return deserialized XML-RPC response object
     * @throws Exception if network connection fails or FLRig returns an XML-RPC fault
     */
    private Object execute(String method, Object... params) throws Exception {
        return client.execute(method, params);
    }

    /**
     * Queues a fire-and-forget XML-RPC command onto the background RPC worker thread,
     * logging any transport error to {@code System.err}.
     *
     * @param method FLRig XML-RPC method name
     * @param params optional method arguments
     */
    private void executeAsync(String method, Object... params) {
        rpcExecutor.submit(() -> {
            try {
                execute(method, params);
            } catch (Exception e) {
                System.err.println("XML-RPC error [" + method + "]: " + e.getMessage());
            }
        });
    }

    /**
     * Synchronously sends a raw Yaesu ASCII CAT command string (terminated with {@code ';'})
     * through FLRig's {@code rig.cat_string} passthrough method and returns any reply string.
     *
     * @param catCommand Yaesu FTDX10 CAT command (e.g., {@code "NR0;"} or {@code "PA01;"})
     * @return trimmed CAT response string, or {@code ""} on failure/no reply
     */
    private String sendCatSync(String catCommand) {
        try {
            Object resp = execute("rig.cat_string", catCommand);
            return resp != null ? resp.toString().trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Asynchronously dispatches a raw Yaesu CAT command string on the background RPC worker.
     *
     * @param catCommand Yaesu FTDX10 CAT command terminated by {@code ';'}
     */
    private void sendCatAsync(String catCommand) {
        rpcExecutor.submit(() -> sendCatSync(catCommand));
    }

    // =========================================================================
    //  Transceiver Control Actions
    // =========================================================================

    /**
     * Parses a user-entered frequency string (in Hz, ignoring optional thousands commas)
     * and sets the active VFO via {@code rig.set_vfo}, falling back to legacy
     * {@code main.set_frequency} if needed.
     *
     * @param freqHzStr target frequency in Hertz (e.g., {@code "14074000"} or {@code "14,074,000"})
     */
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

    /**
     * Reads the active VFO frequency from FLRig and steps it up or down by {@code deltaHz},
     * clamping to the FTDX10 receiver lower limit of 30 kHz.
     *
     * @param deltaHz signed frequency offset in Hertz (e.g., {@code -1000}, {@code +100})
     */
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

    /**
     * Switches the active VFO between VFO-A and VFO-B.
     *
     * @param vfo {@code "A"} or {@code "B"}
     */
    private void setVfoAb(String vfo) {
        if (vfo != null) {
            executeAsync("rig.set_AB", vfo);
        }
    }

    /**
     * Sets the operating demodulation/modulation mode (e.g., {@code "USB"}, {@code "DATA-U"},
     * {@code "CW-U"}) and invalidates {@link #lastLoadedMode} so the next poll cycle reloads
     * the mode-specific IF filter bandwidth table.
     *
     * @param mode mode identifier matching FLRig's {@code rig.get_modes} list
     */
    private void setMode(String mode) {
        rpcExecutor.submit(() -> {
            try {
                execute("rig.set_mode", mode);
                // Force bandwidth list refresh on next poll cycle since BW tables vary per mode
                lastLoadedMode = "";
            } catch (Exception e) {
                System.err.println("Set Mode error: " + e.getMessage());
            }
        });
    }

    /**
     * Applies the selected IF filter bandwidth in FLRig using its 0-based table index
     * ({@code rig.set_bw}), falling back to integer Hz ({@code rig.set_bandwidth}) if the
     * XML-RPC server build expects raw Hz values.
     *
     * @param selectedIdx 0-based index selected in {@link #cmbBandwidth}
     * @param label       display label of the selected bandwidth (e.g., {@code "2400"})
     */
    private void setBandwidthSelection(int selectedIdx, String label) {
        rpcExecutor.submit(() -> {
            if (selectedIdx < 0 || label == null) return;
            try {
                // rig.set_bw expects the 0-based index into the rig's active BW table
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

    /**
     * Sets the RF transmit power ceiling (5 to 100 Watts on the FTDX10).
     * Uses FLRig's {@code rig.set_power}, falling back to direct Yaesu CAT {@code PCxxx;}
     * if unsupported by the active FLRig driver.
     *
     * @param watts desired RF output power in Watts [5..100]
     */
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

    /**
     * Keys or unkeys the transmitter Push-To-Talk (PTT) line via FLRig.
     *
     * @param tx {@code true} to transmit (PTT ON), {@code false} to return to receive (PTT OFF)
     */
    private void setPtt(boolean tx) {
        rpcExecutor.submit(() -> {
            try {
                execute("rig.set_ptt", tx ? 1 : 0);
            } catch (Exception e) {
                System.err.println("PTT error: " + e.getMessage());
            }
        });
    }

    /**
     * Initiates an automatic antenna tuner (ATU) matching cycle on the FTDX10.
     * Tries FLRig's {@code rig.tune} RPC first, falling back to Yaesu CAT {@code AC002;}.
     */
    private void triggerTune() {
        rpcExecutor.submit(() -> {
            try {
                execute("rig.tune");
            } catch (Exception e) {
                // FTDX10 CAT ATU start tune command (AC002;)
                sendCatSync("AC002;");
            }
        });
    }

    /**
     * Toggles the FTDX10 Digital Noise Reduction (DNR) state and, when enabling,
     * immediately applies the selected filter algorithm level (1..15).
     *
     * @param enabled {@code true} to enable DNR ({@code NR01;}), {@code false} for off ({@code NR00;})
     * @param level   DNR algorithm profile [1..15] ({@code RL001;}..{@code RL015;})
     */
    private void setFtdx10Dnr(boolean enabled, int level) {
        rpcExecutor.submit(() -> {
            sendCatSync(enabled ? "NR01;" : "NR00;");
            if (enabled) {
                int clamped = Math.max(1, Math.min(15, level));
                sendCatSync(String.format("RL0%02d;", clamped));
            }
        });
    }

    /**
     * Updates the FTDX10 DNR algorithm level (1..15) via Yaesu CAT {@code RL0xx;}.
     *
     * @param level DNR level [1..15]
     */
    private void setFtdx10DnrLevel(int level) {
        rpcExecutor.submit(() -> {
            int clamped = Math.max(1, Math.min(15, level));
            sendCatSync(String.format("RL0%02d;", clamped));
        });
    }

    /**
     * Toggles the FTDX10 IF Noise Blanker (NB) and applies its blanking level (1..10) when active.
     *
     * @param enabled {@code true} for NB ON ({@code NB01;}), {@code false} for NB OFF ({@code NB00;})
     * @param level   NB threshold level [1..10] ({@code NL0001;}..{@code NL0010;})
     */
    private void setFtdx10Nb(boolean enabled, int level) {
        rpcExecutor.submit(() -> {
            sendCatSync(enabled ? "NB01;" : "NB00;");
            if (enabled) {
                int clamped = Math.max(1, Math.min(10, level));
                sendCatSync(String.format("NL0%03d;", clamped));
            }
        });
    }

    /**
     * Updates the FTDX10 IF Noise Blanker threshold level (1..10) via Yaesu CAT {@code NL0xxx;}.
     *
     * @param level NB level [1..10]
     */
    private void setFtdx10NbLevel(int level) {
        rpcExecutor.submit(() -> {
            int clamped = Math.max(1, Math.min(10, level));
            sendCatSync(String.format("NL0%03d;", clamped));
        });
    }

    // =========================================================================
    //  FTDX10 CAT Meter & Telemetry Parsers
    // =========================================================================

    /**
     * Queries a raw Yaesu FTDX10 internal hardware meter using the {@code RM} (Read Meter)
     * CAT command via FLRig passthrough.
     *
     * <p>The FTDX10 CAT protocol formats responses as {@code RM<p1><P2:3 digits><P3:3 digits>;}
     * (for example, {@code "RM7095000;"}), where:</p>
     * <ul>
     *   <li>{@code p1} = Meter selector ID ({@code 5} = PO Power, {@code 6} = SWR, {@code 7} = IDD PA Current)</li>
     *   <li>{@code P2} = Primary meter deflection from {@code 000} to {@code 255}</li>
     *   <li>{@code P3} = Sub-receiver / reserved digits ({@code 000})</li>
     * </ul>
     *
     * @param meterId Yaesu RM selector digit (e.g., 5, 6, or 7)
     * @return raw integer meter reading in range [0, 255], or {@code -1} if unavailable/malformed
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

    /**
     * Reads live RF transmit power output in Watts during TX.
     *
     * <p>Queries FLRig's {@code rig.get_pwrmeter} (applying {@code rig.get_pwrmeter_scale}
     * if present), and falls back to piecewise-linear interpolation of Yaesu CAT {@code RM5;}
     * (0..255 PO meter deflection) if FLRig reports zero during active transmission.</p>
     *
     * @param txActive {@code true} if PTT is currently engaged
     * @return estimated RF output power in Watts (0.0 when receiving)
     */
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
            // Direct FTDX10 CAT RM5 fallback (PO meter 0..255 -> 0..110 W calibrated curve)
            int rawPo = readFtdx10RawMeter(5);
            if (rawPo > 0) {
                pwr = interpolateTable(rawPo,
                        new double[]{0, 32, 72, 120, 165, 220, 255},
                        new double[]{0, 5, 10, 25, 50, 100, 110});
            }
        }
        return txActive ? pwr : 0.0;
    }

    /**
     * Reads live antenna Standing Wave Ratio (SWR) during TX using a 3-tier fallback strategy:
     * <ol>
     *   <li>Direct calibrated SWR from FLRig {@code rig.get_SWR} (if supported by FLRig version).</li>
     *   <li>FLRig 0..100 SWR meter deflection ({@code rig.get_swrmeter}) mapped onto a standard VSWR curve.</li>
     *   <li>Direct Yaesu FTDX10 CAT {@code RM6;} (0..255 SWR meter) interpolated onto FTDX10 scale landmarks.</li>
     * </ol>
     *
     * @param txActive {@code true} if PTT is currently engaged
     * @return VSWR ratio &gt;= 1.0 (returns {@code 1.0} in RX)
     */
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

    /**
     * Reads final RF Power Amplifier Drain Current (Idd in Amperes) via Yaesu CAT {@code RM7;}.
     * Polled at full rate (5 Hz) during TX and decimated to 1 Hz during RX to minimize CAT traffic.
     *
     * @param txActive {@code true} if PTT is currently engaged
     * @return PA drain current in Amperes [0.0..25.0]
     */
    private double readPaCurrentAmps(boolean txActive) {
        // Query FTDX10 RM7; (IDD PA Drain Current: 0..255 maps linearly across 0..25 A scale)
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

    /**
     * Performs piecewise-linear interpolation over monotonically increasing breakpoint arrays
     * {@code xs} and {@code ys}, clamping out-of-range inputs to the first or last output value.
     *
     * @param x  input meter deflection value
     * @param xs monotonically increasing domain breakpoints
     * @param ys corresponding calibrated engineering values
     * @return linearly interpolated output value
     */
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

    /**
     * Executes an XML-RPC call while suppressing any exceptions (useful for optional
     * or version-dependent FLRig telemetry methods).
     *
     * @param method FLRig XML-RPC method name
     * @param params optional parameters
     * @return response object, or {@code null} if an error occurred
     */
    private Object executeQuiet(String method, Object... params) {
        try {
            return execute(method, params);
        } catch (Exception e) {
            return null;
        }
    }

    // =========================================================================
    //  Dynamic Mode & Bandwidth Table Extraction
    // =========================================================================

    /**
     * Unpacks an XML-RPC array response (such as {@code rig.get_modes} or nested
     * {@code rig.get_bws}) into a clean list of non-empty strings.
     *
     * @param rpcResult               raw deserialized {@code Object[]} returned by Apache XML-RPC
     * @param stripHeaderIfNonNumeric when {@code true}, drops element 0 if it contains no digits
     *                                (e.g., FLRig's {@code "WIDTH"} table header)
     * @return ordered list of mode or bandwidth strings
     */
    private List<String> fetchStringList(Object rpcResult, boolean stripHeaderIfNonNumeric) {
        List<String> list = new ArrayList<>();
        if (rpcResult instanceof Object[]) {
            Object[] outer = (Object[]) rpcResult;
            // rig.get_bws often returns nested Object[]{ Object[]{ "WIDTH", "50", "100", ... } }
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

    /**
     * Extracts the primary active IF bandwidth label from {@code rig.get_bw}, which FLRig
     * returns either as a single string or a 2-element {@code Object[]} (width/shift).
     *
     * @param bwResult raw response from {@code rig.get_bw}
     * @return active bandwidth string, or {@code ""} if empty
     */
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

    // =========================================================================
    //  Background Polling & Safe RX Keep-Alive Loop
    // =========================================================================

    /**
     * Starts the recurring background poll task on {@link #rpcExecutor} with a fixed
     * post-completion delay of {@link #POLL_INTERVAL_MS} (200 ms).
     */
    private void startPollingLoop() {
        rpcExecutor.scheduleWithFixedDelay(this::pollRigOnce, 100, POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Executes a single end-to-end synchronization pass against FLRig and the FTDX10:
     * <ol>
     *   <li>Verifies rig connectivity ({@code rig.get_xcvr}) and PTT state ({@code rig.get_ptt}).</li>
     *   <li>Checks whether the 3-minute RX-only keep-alive timer is due.</li>
     *   <li>Reads high-priority analog meter values (S-meter in RX; Power, SWR, and PA Id in TX).</li>
     *   <li>Reads VFO frequency, active VFO A/B, mode, dynamic bandwidth lists, and slider gains.</li>
     *   <li>Every 10th cycle (~2 seconds) while in RX, queries FTDX10 DSP/front-end states via CAT.</li>
     *   <li>Marshals all collected state onto the Swing EDT via {@link SwingUtilities#invokeLater}
     *       inside an {@code isUpdatingFromCode = true} guard block.</li>
     * </ol>
     */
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

            // Snapshot effectively-final copies for Swing EDT lambda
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

                    // Do not overwrite frequency field while operator is actively typing in it
                    if (!txtFrequency.hasFocus()) {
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

                    // Update sliders only when user is not actively dragging the thumb
                    if (!sldVolume.getValueIsAdjusting()) sldVolume.setValue(volume);
                    if (!sldRfGain.getValueIsAdjusting()) sldRfGain.setValue(rfGain);
                    if (!sldPower.getValueIsAdjusting() && txPwrSetting >= 5) sldPower.setValue(txPwrSetting);
                    if (!sldMicGain.getValueIsAdjusting()) sldMicGain.setValue(micGain);

                    // Apply FTDX10 DSP & Front-End states when refreshed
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

                // Push latest telemetry readings to custom analog panel meters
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

    /**
     * Performs a brief +10 Hz VFO excursion for 350 ms and restores the exact original
     * dial frequency (provided PTT was not keyed in the interim). Resets the FTDX10's
     * internal APO (Auto Power-Off) inactivity timer without audible disruption.
     */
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

    /**
     * Safely parses an arbitrary XML-RPC result object into a {@code double}.
     *
     * @param val      boxed numeric or string object returned by XML-RPC
     * @param fallback default value returned if {@code val} is null or unparseable
     * @return parsed double or {@code fallback}
     */
    private static double parseDoubleSafe(Object val, double fallback) {
        if (val == null) return fallback;
        try {
            return Double.parseDouble(val.toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /**
     * Safely parses a substring (such as fixed-width CAT digits) into an {@code int}.
     *
     * @param val      string slice containing decimal digits
     * @param fallback default value returned on null or parse failure
     * @return parsed integer or {@code fallback}
     */
    private static int parseIntSafe(String val, int fallback) {
        try {
            return Integer.parseInt(val.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    /**
     * Application entry point. Launches the Swing GUI on the AWT Event Dispatch Thread.
     *
     * @param args command-line arguments (unused)
     */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new FLRigGuiControl().setVisible(true));
    }
}
