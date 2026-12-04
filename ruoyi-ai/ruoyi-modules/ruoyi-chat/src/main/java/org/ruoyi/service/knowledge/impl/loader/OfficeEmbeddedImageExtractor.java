package org.ruoyi.service.knowledge.impl.loader;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.hslf.usermodel.HSLFSlideShow;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.sl.usermodel.PictureData;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.ruoyi.service.industryfund.VisionDocumentExtractor;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Extracts meaningful embedded Office images and sends them to the configured vision model. */
@Component
@RequiredArgsConstructor
@Slf4j
public class OfficeEmbeddedImageExtractor {
    private static final int MIN_IMAGE_BYTES = 2 * 1024;
    private static final int MIN_WIDTH = 120;
    private static final int MIN_HEIGHT = 80;
    private static final int MAX_IMAGES = 20;

    private final VisionDocumentExtractor visionExtractor;

    public String extractWordImages(byte[] officeBytes) {
        return recognize(extractWordPictureData(officeBytes), "Word");
    }

    public String extractPowerPointImages(byte[] officeBytes) {
        return recognize(extractPowerPointPictureData(officeBytes), "PowerPoint");
    }

    private List<OfficeImage> extractWordPictureData(byte[] bytes) {
        try {
            if (isOoxml(bytes)) {
                try (OPCPackage pkg = OPCPackage.open(new ByteArrayInputStream(bytes));
                     XWPFDocument document = new XWPFDocument(pkg)) {
                    return document.getAllPictures().stream()
                        .map(this::fromXwpfPicture).toList();
                }
            }
            try (HWPFDocument document = new HWPFDocument(new ByteArrayInputStream(bytes))) {
                return document.getPicturesTable().getAllPictures().stream()
                    .map(picture -> new OfficeImage(picture.getContent(), picture.suggestFileExtension()))
                    .toList();
            }
        } catch (Exception e) {
            throw new RuntimeException("Word内嵌图片提取失败", e);
        }
    }

    private List<OfficeImage> extractPowerPointPictureData(byte[] bytes) {
        try {
            if (isOoxml(bytes)) {
                try (XMLSlideShow slideShow = new XMLSlideShow(new ByteArrayInputStream(bytes))) {
                    return slideShow.getPictureData().stream().map(this::fromPoiPicture).toList();
                }
            }
            try (HSLFSlideShow slideShow = new HSLFSlideShow(new ByteArrayInputStream(bytes))) {
                return slideShow.getPictureData().stream().map(this::fromPoiPicture).toList();
            }
        } catch (Exception e) {
            throw new RuntimeException("PowerPoint内嵌图片提取失败", e);
        }
    }

    private String recognize(List<OfficeImage> images, String sourceName) {
        StringBuilder result = new StringBuilder();
        Set<String> hashes = new HashSet<>();
        int recognized = 0;
        for (OfficeImage image : images) {
            if (recognized >= MAX_IMAGES || !isMeaningful(image.bytes())) continue;
            String hash = sha256(image.bytes());
            if (!hashes.add(hash)) continue;
            recognized++;
            try {
                String text = visionExtractor.extract(image.bytes(), mimeType(image.extension()));
                if (text != null && !text.isBlank()) {
                    result.append("\n\n[").append(sourceName).append("内嵌图片 ")
                        .append(recognized).append("]\n").append(text.trim());
                }
            } catch (Exception e) {
                // 单张图片失败只影响该图片，继续处理其余图片和 Office 正文。
                log.warn("{}内嵌图片视觉识别失败，已跳过 image={}, reason={}",
                    sourceName, recognized, e.getMessage());
            }
        }
        return result.toString();
    }

    private boolean isMeaningful(byte[] bytes) {
        if (bytes == null || bytes.length < MIN_IMAGE_BYTES) return false;
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            return image != null && image.getWidth() >= MIN_WIDTH && image.getHeight() >= MIN_HEIGHT;
        } catch (Exception ignored) {
            return false;
        }
    }

    private OfficeImage fromXwpfPicture(XWPFPictureData picture) {
        return new OfficeImage(picture.getData(), picture.suggestFileExtension());
    }

    private OfficeImage fromPoiPicture(PictureData picture) {
        return new OfficeImage(picture.getData(), picture.getType().extension);
    }

    private boolean isOoxml(byte[] bytes) {
        return bytes != null && bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K';
    }

    private String mimeType(String extension) {
        String ext = extension == null ? "" : extension.toLowerCase(Locale.ROOT).replace(".", "");
        return switch (ext) {
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "bmp", "dib" -> "image/bmp";
            case "tif", "tiff" -> "image/tiff";
            case "webp" -> "image/webp";
            default -> "image/jpeg";
        };
    }

    private String sha256(byte[] bytes) {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private record OfficeImage(byte[] bytes, String extension) { }
}
