package org.ruoyi.factory;

import org.apache.commons.lang3.StringUtils;
import org.ruoyi.constant.FileTypeConstants;
import org.ruoyi.service.knowledge.ResourceLoader;
import org.ruoyi.service.knowledge.impl.loader.*;
import org.ruoyi.service.knowledge.impl.split.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

@Component
public class ResourceLoaderFactory {
    private final CharacterTextSplitter characterTextSplitter;
    private final CodeTextSplitter codeTextSplitter;
    private final MarkdownTextSplitter markdownTextSplitter;
    private final ExcelTextSplitter excelTextSplitter;
    private final WordLoader wordLoader;
    private final PowerPointLoader powerPointLoader;
    private final ImageVisionLoader imageVisionLoader;
    private final PdfFileLoader pdfFileLoader;

    @Autowired
    public ResourceLoaderFactory(CharacterTextSplitter characterTextSplitter,
                                 CodeTextSplitter codeTextSplitter,
                                 MarkdownTextSplitter markdownTextSplitter,
                                 ExcelTextSplitter excelTextSplitter,
                                 WordLoader wordLoader,
                                 PowerPointLoader powerPointLoader,
                                 ImageVisionLoader imageVisionLoader,
                                 PdfFileLoader pdfFileLoader) {
        this.characterTextSplitter = characterTextSplitter;
        this.codeTextSplitter = codeTextSplitter;
        this.markdownTextSplitter = markdownTextSplitter;
        this.excelTextSplitter = excelTextSplitter;
        this.wordLoader = wordLoader;
        this.powerPointLoader = powerPointLoader;
        this.imageVisionLoader = imageVisionLoader;
        this.pdfFileLoader = pdfFileLoader;
    }

    /** 保留纯文本分片回归测试使用的轻量构造方式。 */
    public ResourceLoaderFactory(CharacterTextSplitter characterTextSplitter,
                                 CodeTextSplitter codeTextSplitter,
                                 MarkdownTextSplitter markdownTextSplitter,
                                 ExcelTextSplitter excelTextSplitter) {
        this(characterTextSplitter, codeTextSplitter, markdownTextSplitter, excelTextSplitter,
            null, null, null, null);
    }

    public ResourceLoader getLoaderByFileType(String fileType) {
        fileType = StringUtils.lowerCase(StringUtils.removeStart(StringUtils.trim(fileType), "."));
        if (FileTypeConstants.isTextFile(fileType)) {
            return new TextFileLoader(characterTextSplitter);
        } else if (FileTypeConstants.isWord(fileType)) {
            return wordLoader;
        } else if (FileTypeConstants.isPdf(fileType)) {
            return pdfFileLoader;
        } else if (FileTypeConstants.isMdFile(fileType)) {
            return new MarkDownFileLoader(markdownTextSplitter);
        } else if (FileTypeConstants.isCodeFile(fileType)) {
            return new CodeFileLoader(codeTextSplitter);
        } else if (FileTypeConstants.isExcel(fileType)) {
            return new ExcelFileLoader(excelTextSplitter);
        } else if (FileTypeConstants.isPowerPoint(fileType)) {
            return powerPointLoader;
        } else if (FileTypeConstants.isImage(fileType)) {
            return imageVisionLoader;
        } else {
            return new TextFileLoader(characterTextSplitter);
        }
    }
}
