package org.ruoyi.service.chat;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.ruoyi.common.chat.domain.dto.request.ChatFileInput;
import org.ruoyi.common.chat.domain.dto.request.ChatImageInput;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.constant.FileTypeConstants;
import org.ruoyi.factory.ResourceLoaderFactory;
import org.ruoyi.service.industryfund.VisionDocumentExtractor;
import org.ruoyi.service.knowledge.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 把聊天附件转换为可供文本模型理解的上下文。
 * Word、Excel、PPT、PDF、文本和代码使用项目现有解析器，其它文档回退到 Apache Tika。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ChatAttachmentExtractor {

    private static final int MAX_CHARS_PER_FILE = 40_000;
    private static final int MAX_TOTAL_CHARS = 80_000;

    private final ResourceLoaderFactory resourceLoaderFactory;
    private final VisionDocumentExtractor visionDocumentExtractor;

    public String extract(List<ChatFileInput> files) {
        if (files == null || files.isEmpty()) {
            return "";
        }
        StringBuilder context = new StringBuilder();
        for (ChatFileInput file : files) {
            if (file == null) {
                continue;
            }
            if (context.length() >= MAX_TOTAL_CHARS) {
                context.append("\n[其余附件因模型上下文长度限制未展开]\n");
                break;
            }
            String name = StringUtils.defaultIfBlank(file.getName(), "未命名文件");
            if (isNativeMedia(file.getMimeType())) {
                context.append("\n\n===== 附件：").append(name).append(" =====\n")
                    .append("[音视频文件已随本轮消息上传；若当前所选模型不支持音视频输入，则无法转写其内容]");
                continue;
            }
            try {
                byte[] bytes = Base64.getDecoder().decode(file.getBase64Data());
                String extracted = extractOne(name, bytes);
                extracted = StringUtils.trimToEmpty(extracted).replace("\u0000", "");
                if (StringUtils.isBlank(extracted)) {
                    extracted = "[未能从该文件提取可读文本；请说明当前模型可能不支持此二进制格式]";
                }
                int remaining = MAX_TOTAL_CHARS - context.length();
                int limit = Math.min(Math.min(extracted.length(), MAX_CHARS_PER_FILE), Math.max(remaining, 0));
                context.append("\n\n===== 附件：").append(name).append(" =====\n")
                    .append(extracted, 0, limit);
                if (limit < extracted.length()) {
                    context.append("\n[附件内容较长，已按当前模型上下文限制截断]");
                }
            } catch (Exception e) {
                log.warn("聊天附件解析失败, file={}, reason={}", name, e.getMessage());
                context.append("\n\n===== 附件：").append(name).append(" =====\n")
                    .append("[文件已随本轮消息上传，但内容解析失败：")
                    .append(safeReason(e)).append("]");
            }
        }
        return context.toString();
    }

    /**
     * 图片优先走已配置的视觉模型；未配置或调用失败时回退到 Apache Tika/Tesseract OCR。
     */
    public String extractImages(List<ChatImageInput> images, String userQuestion) {
        if (images == null || images.isEmpty()) {
            return "";
        }
        StringBuilder context = new StringBuilder();
        for (ChatImageInput image : images) {
            String name = image == null ? "未命名图片" : StringUtils.defaultIfBlank(image.getName(), "未命名图片");
            try {
                byte[] bytes = Base64.getDecoder().decode(image.getBase64Data());
                String extracted;
                try {
                    extracted = visionDocumentExtractor.describe(bytes, image.getMimeType(), userQuestion);
                } catch (Exception visionError) {
                    log.debug("视觉模型不可用，回退本地 OCR, file={}, reason={}", name, visionError.getMessage());
                    extracted = extractImageLocally(bytes, image.getMimeType());
                }
                extracted = StringUtils.trimToEmpty(extracted).replace("\u0000", "");
                context.append("\n\n===== 图片：").append(name).append(" =====\n");
                if (StringUtils.isBlank(extracted)) {
                    context.append("[图片已上传，但当前未配置视觉模型且本地 OCR 未识别出文字]");
                } else {
                    int limit = Math.min(extracted.length(), MAX_CHARS_PER_FILE);
                    context.append(extracted, 0, limit);
                    if (limit < extracted.length()) {
                        context.append("\n[图片识别结果较长，已截断]");
                    }
                }
            } catch (Exception e) {
                log.warn("聊天图片预处理失败, file={}, reason={}", name, e.getMessage());
                context.append("\n\n===== 图片：").append(name).append(" =====\n")
                    .append("[图片预处理失败：").append(safeReason(e)).append("]");
            }
        }
        return context.toString();
    }

    private String extractImageLocally(byte[] bytes, String mimeType) {
        Path tempImage = null;
        try {
            String suffix = "image/png".equalsIgnoreCase(mimeType) ? ".png" : ".jpg";
            tempImage = Files.createTempFile("ruoyi-chat-image-", suffix);
            Files.write(tempImage, bytes);
            Process process = new ProcessBuilder(
                "tesseract", tempImage.toString(), "stdout", "-l", "chi_sim+eng"
            ).redirectErrorStream(true).start();
            CompletableFuture<byte[]> outputFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    return process.getInputStream().readAllBytes();
                } catch (Exception e) {
                    throw new IllegalStateException("读取本地 OCR 输出失败", e);
                }
            });
            boolean finished = process.waitFor(60, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("本地 OCR 超时");
            }
            String result = new String(outputFuture.get(5, TimeUnit.SECONDS), StandardCharsets.UTF_8);
            if (process.exitValue() == 0 && StringUtils.isNotBlank(result)) {
                return result;
            }
        } catch (Exception e) {
            log.debug("Tesseract OCR 不可用，回退 Apache Tika: {}", e.getMessage());
        } finally {
            if (tempImage != null) {
                try {
                    Files.deleteIfExists(tempImage);
                } catch (Exception ignored) {
                    log.debug("清理聊天 OCR 临时图片失败: {}", tempImage);
                }
            }
        }
        Document document = new ApacheTikaDocumentParser().parse(new ByteArrayInputStream(bytes));
        return document.text();
    }

    private String extractOne(String fileName, byte[] bytes) {
        String extension = extension(fileName);
        if (isProjectSupported(extension)) {
            ResourceLoader loader = resourceLoaderFactory.getLoaderByFileType(extension);
            return loader.getContent(new ByteArrayInputStream(bytes));
        }
        Document document = new ApacheTikaDocumentParser().parse(new ByteArrayInputStream(bytes));
        return document.text();
    }

    private boolean isProjectSupported(String extension) {
        return FileTypeConstants.isTextFile(extension)
            || FileTypeConstants.isWord(extension)
            || FileTypeConstants.isPdf(extension)
            || FileTypeConstants.isMdFile(extension)
            || FileTypeConstants.isCodeFile(extension)
            || FileTypeConstants.isExcel(extension)
            || FileTypeConstants.isPowerPoint(extension);
    }

    private String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot >= 0 && dot < fileName.length() - 1
            ? fileName.substring(dot + 1).toLowerCase()
            : "";
    }

    private boolean isNativeMedia(String mimeType) {
        String type = StringUtils.lowerCase(StringUtils.trimToEmpty(mimeType));
        return type.startsWith("audio/") || type.startsWith("video/");
    }

    private String safeReason(Exception e) {
        String message = StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName());
        return StringUtils.substring(message.replace('\n', ' ').replace('\r', ' '), 0, 160);
    }
}
