package com.taskq.jobs.imageresizer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Image Resizer. Loads an image from {@code payload.sourcePath} if supplied, otherwise
 * synthesizes one, then rescales it to {@code payload.targetWidth} preserving aspect ratio.
 * Uses javax.imageio + java.awt only — no third-party image library.
 *
 * <p>Simulated failure (~10%, per docs/09-docker-jobs.md): unreachable/corrupt source image.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.10;

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        int targetWidth = JobEnv.intField(payload, "targetWidth", 800, 16, 8192);
        int imageCount = JobEnv.intField(payload, "imageCount", 12, 1, 500);
        String sourcePath = JobEnv.stringField(payload, "sourcePath");

        JobEnv.log(correlationId, "Image Resizer starting: targetWidth=" + targetWidth
                + " imageCount=" + imageCount
                + " source=" + (sourcePath == null ? "<synthesized>" : sourcePath));

        try {
            if (JobEnv.shouldFail(payload, FAILURE_RATE)) {
                throw new IllegalStateException("Source image unreachable or corrupt: "
                        + (sourcePath == null ? "synthetic://source" : sourcePath));
            }

            BufferedImage source = sourcePath != null ? ImageIO.read(new File(sourcePath)) : synthesize(1920, 1080);
            if (source == null) {
                throw new IllegalStateException("Unsupported or unreadable image at " + sourcePath);
            }

            long totalBytes = 0;
            for (int i = 1; i <= imageCount; i++) {
                totalBytes += encodedSize(resize(source, targetWidth));
                if (i % Math.max(1, imageCount / 4) == 0) {
                    JobEnv.log(correlationId, "Resized " + i + "/" + imageCount + " images");
                }
            }

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, "Completed: " + imageCount + " images resized to width "
                    + targetWidth + ", " + (totalBytes / 1024) + " KB produced, exiting 0");
            System.exit(0);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    private static BufferedImage synthesize(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 60; i++) {
            g.setColor(new Color(random.nextInt(256), random.nextInt(256), random.nextInt(256)));
            g.fillRect(random.nextInt(width), random.nextInt(height), random.nextInt(400), random.nextInt(400));
        }
        g.dispose();
        return image;
    }

    private static BufferedImage resize(BufferedImage source, int targetWidth) {
        int targetHeight = Math.max(1, source.getHeight() * targetWidth / source.getWidth());
        BufferedImage target = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, 0, 0, targetWidth, targetHeight, null);
        g.dispose();
        return target;
    }

    private static long encodedSize(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.size();
    }

    private Main() {
    }
}
