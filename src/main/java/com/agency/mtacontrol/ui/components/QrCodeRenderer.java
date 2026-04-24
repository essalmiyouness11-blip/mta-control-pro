package com.agency.mtacontrol.ui.components;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumMap;
import java.util.Map;

/**
 * Render a UTF-8 payload as a QR code {@link Image} for JavaFX display.
 * Wraps ZXing so callers don't need to know about BitMatrix / pixel plumbing.
 *
 * <p>Renders straight into a {@link WritableImage} via {@link PixelWriter} —
 * no dependency on {@code javafx.swing.SwingFXUtils} or java.desktop, which
 * would bloat the runtime image.
 *
 * <p>Join codes for v2 team sync are base64 JSON — typically 200-400 chars
 * depending on bucket + prefix length. QR capacity comfortably handles up
 * to ~1200 chars at medium error correction, so no practical upper bound
 * to worry about.
 */
public final class QrCodeRenderer {

    private static final Logger log = LoggerFactory.getLogger(QrCodeRenderer.class);

    private QrCodeRenderer() {}

    /**
     * Render {@code payload} as a QR code image sized to {@code edgePx}
     * pixels per side. Returns null on encoding failure (e.g. payload
     * too large for QR); callers should fall back to text.
     */
    public static Image render(String payload, int edgePx) {
        if (payload == null || payload.isEmpty()) return null;
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.MARGIN, 1);

            BitMatrix matrix = new QRCodeWriter().encode(
                    payload, BarcodeFormat.QR_CODE, edgePx, edgePx, hints);

            int w = matrix.getWidth();
            int h = matrix.getHeight();
            WritableImage image = new WritableImage(w, h);
            PixelWriter writer = image.getPixelWriter();
            int black = 0xFF000000;
            int white = 0xFFFFFFFF;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    writer.setArgb(x, y, matrix.get(x, y) ? black : white);
                }
            }
            return image;
        } catch (Exception e) {
            log.warn("Could not render QR code: {}", e.getMessage());
            return null;
        }
    }
}
