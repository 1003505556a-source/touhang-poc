package org.ruoyi.service.prospectus;

import java.util.List;

public final class ProspectusContent {
    public static final String MISSING = "缺资料，AI 自动拟写，待人工核实";

    private ProspectusContent() {
    }

    public record Passage(String location, String text, String method) { }

    public record Source(String reference, String fileName, String location, String text) { }

    public record Block(String id, String kind, String text, List<List<String>> rows,
                        boolean missing, String note, List<String> sources, Integer outlineLevel) {
        public Block(String id, String kind, String text, List<List<String>> rows, boolean missing, String note,
                     List<String> sources) {
            this(id, kind, text, rows, missing, note, sources, null);
        }
        public boolean table() {
            return "table".equals(kind);
        }

        public boolean heading() {
            return "heading".equals(kind);
        }
    }

    public record Chapter(String id, String title, List<Block> blocks, boolean reviewed, Integer sourceRevision,
                          List<String> omittedBlockIds) {
        public Chapter {
            omittedBlockIds = omittedBlockIds == null ? List.of() : List.copyOf(omittedBlockIds);
        }
        public Chapter(String id, String title, List<Block> blocks, boolean reviewed, Integer sourceRevision) {
            this(id, title, blocks, reviewed, sourceRevision, List.of());
        }
    }
}

