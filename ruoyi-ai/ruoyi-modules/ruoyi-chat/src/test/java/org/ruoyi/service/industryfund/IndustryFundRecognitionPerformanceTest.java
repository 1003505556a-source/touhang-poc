package org.ruoyi.service.industryfund;

import com.baomidou.lock.annotation.Lock4j;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.ruoyi.common.core.exception.ServiceException;
import org.ruoyi.domain.vo.knowledge.KnowledgeRetrievalVo;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class IndustryFundRecognitionPerformanceTest {

    @Test
    void directDocumentEvidenceLimitsTotalAndKeepsDocumentDiversity() {
        List<KnowledgeRetrievalVo> selected = IndustryFundRecognitionService.selectPersistedEvidence(List.of(
            fragment("doc-a", 0), fragment("doc-a", 1), fragment("doc-a", 2),
            fragment("doc-b", 0), fragment("doc-c", 0)), 4);

        assertEquals(4, selected.size());
        assertEquals(2, selected.stream().filter(hit -> "doc-a".equals(hit.getDocId())).count());
        assertTrue(selected.stream().anyMatch(hit -> "doc-b".equals(hit.getDocId())));
        assertTrue(selected.stream().anyMatch(hit -> "doc-c".equals(hit.getDocId())));
    }

    @Test
    void persistedEvidenceFallbackKeepsAllSingleDocumentFragmentsWithinLimit() {
        List<KnowledgeRetrievalVo> selected = IndustryFundRecognitionService.selectPersistedEvidence(List.of(
            fragment("doc-a", 0), fragment("doc-a", 1), fragment("doc-a", 2)), 24);

        assertEquals(3, selected.size());
        assertEquals(List.of(0, 1, 2), selected.stream().map(KnowledgeRetrievalVo::getIdx).toList());
    }

    @Test
    void persistedEvidenceFallbackInterleavesMultipleDocuments() {
        List<KnowledgeRetrievalVo> selected = IndustryFundRecognitionService.selectPersistedEvidence(List.of(
            fragment("doc-a", 0), fragment("doc-a", 1),
            fragment("doc-b", 0), fragment("doc-b", 1)), 3);

        assertEquals(List.of("doc-a", "doc-b", "doc-a"),
            selected.stream().map(KnowledgeRetrievalVo::getDocId).toList());
    }

    @Test
    void retriesOnlyTransientNetworkFailures() {
        assertTrue(IndustryFundRecognitionService.isTransientNetworkError(
            new RuntimeException("wrapped", new SocketTimeoutException("timed out"))));
        assertFalse(IndustryFundRecognitionService.isTransientNetworkError(
            new IllegalArgumentException("invalid request")));
    }

    @Test
    void protectsStartWithDraftScopedDistributedLock() throws Exception {
        Lock4j lock = IndustryFundRecognitionService.class.getMethod("start", Long.class)
            .getAnnotation(Lock4j.class);

        assertEquals("industry-fund-recognition", lock.name());
        assertEquals("#draftId", lock.keys()[0]);
        assertTrue(lock.acquireTimeout() > 0);
    }

    @Test
    void recognizesActiveAndStaleTasks() {
        assertTrue(IndustryFundRecognitionService.isActiveStatus("WAITING"));
        assertTrue(IndustryFundRecognitionService.isActiveStatus("RETRIEVING"));
        assertTrue(IndustryFundRecognitionService.isActiveStatus("RUNNING"));
        assertFalse(IndustryFundRecognitionService.isActiveStatus("COMPLETED"));
        long now = System.currentTimeMillis();
        assertTrue(IndustryFundRecognitionService.isStaleHeartbeat(
            new Date(now - TimeUnit.MINUTES.toMillis(21)), now));
        assertFalse(IndustryFundRecognitionService.isStaleHeartbeat(
            new Date(now - TimeUnit.MINUTES.toMillis(19)), now));
    }

    @Test
    void recoversOnlyCompleteObjectsFromTruncatedModelArray() throws Exception {
        String truncated = "["
            + "{\"fieldCode\":\"projectName\",\"value\":\"项目A\",\"reasoning\":\"含有 } 和 [ 字符\"},"
            + "{\"fieldCode\":\"creditCode\",\"value\":\"123\"},"
            + "{\"fieldCode\":\"businessSummary\",\"value\":\"未结束";

        String recovered = IndustryFundRecognitionService.recoverCompleteJsonArray(truncated);

        assertEquals(2, new ObjectMapper().readTree(recovered).size());
        assertTrue(recovered.endsWith("]"));
    }

    @Test
    void rejectsCompletedRecognitionWithoutSuggestions() {
        ServiceException error = assertThrows(ServiceException.class,
            () -> IndustryFundRecognitionService.ensureSuggestionsFound(0));

        assertTrue(error.getMessage().contains("未识别到可回填字段"));
        IndustryFundRecognitionService.ensureSuggestionsFound(1);
    }

    private KnowledgeRetrievalVo fragment(String docId, int index) {
        return KnowledgeRetrievalVo.builder().docId(docId).idx(index).content("fragment-" + index).build();
    }
}
