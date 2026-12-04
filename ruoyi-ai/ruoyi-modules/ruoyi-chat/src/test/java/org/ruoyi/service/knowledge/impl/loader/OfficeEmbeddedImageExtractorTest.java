package org.ruoyi.service.knowledge.impl.loader;

import org.apache.poi.sl.usermodel.PictureData;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.ruoyi.service.industryfund.VisionDocumentExtractor;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OfficeEmbeddedImageExtractorTest {

    @Test
    void extractsAndDeduplicatesWordImages() throws Exception {
        byte[] image = meaningfulPng();
        byte[] documentBytes;
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPictureData(image, Document.PICTURE_TYPE_PNG);
            document.addPictureData(image, Document.PICTURE_TYPE_PNG);
            document.write(output);
            documentBytes = output.toByteArray();
        }

        VisionDocumentExtractor vision = mock(VisionDocumentExtractor.class);
        when(vision.extract(any(), eq("image/png"))).thenReturn("图片中的金额为100万元");
        String content = new OfficeEmbeddedImageExtractor(vision).extractWordImages(documentBytes);

        assertThat(content).contains("[Word内嵌图片 1]", "图片中的金额为100万元");
        verify(vision, times(1)).extract(any(), eq("image/png"));
    }

    @Test
    void extractsPowerPointImages() throws Exception {
        byte[] presentationBytes;
        try (XMLSlideShow slideShow = new XMLSlideShow();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            slideShow.addPicture(meaningfulPng(), PictureData.PictureType.PNG);
            slideShow.write(output);
            presentationBytes = output.toByteArray();
        }

        VisionDocumentExtractor vision = mock(VisionDocumentExtractor.class);
        when(vision.extract(any(), eq("image/png"))).thenReturn("图片表格内容");
        String content = new OfficeEmbeddedImageExtractor(vision).extractPowerPointImages(presentationBytes);

        assertThat(content).contains("[PowerPoint内嵌图片 1]", "图片表格内容");
    }

    @Test
    void skipsImageWhenVisionModelFails() throws Exception {
        byte[] documentBytes;
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPictureData(meaningfulPng(), Document.PICTURE_TYPE_PNG);
            document.write(output);
            documentBytes = output.toByteArray();
        }

        VisionDocumentExtractor vision = mock(VisionDocumentExtractor.class);
        when(vision.extract(any(), eq("image/png"))).thenThrow(new IllegalStateException("视觉模型不可用"));

        String content = new OfficeEmbeddedImageExtractor(vision).extractWordImages(documentBytes);

        assertThat(content).isEmpty();
    }

    private byte[] meaningfulPng() throws Exception {
        BufferedImage image = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        graphics.setColor(Color.BLACK);
        for (int y = 10; y < image.getHeight(); y += 10) {
            graphics.drawString("测试图片内容 " + y, 10, y);
        }
        graphics.dispose();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
