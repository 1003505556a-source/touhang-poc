CREATE TABLE IF NOT EXISTS biz_prospectus_draft_history (
    project_id BIGINT NOT NULL,
    revision INT NOT NULL,
    elapsed_ms BIGINT NULL,
    draft LONGTEXT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (project_id, revision)
);

INSERT INTO biz_prospectus_draft_history (project_id, revision, elapsed_ms, draft, created_at)
SELECT p.id, p.revision, CASE WHEN p.job_state = 'READY' THEN NULLIF(p.job_elapsed_ms, 0) END,
       p.draft, p.updated_at
FROM biz_prospectus_project p
WHERE p.draft IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM biz_prospectus_draft_history h WHERE h.project_id = p.id
);
