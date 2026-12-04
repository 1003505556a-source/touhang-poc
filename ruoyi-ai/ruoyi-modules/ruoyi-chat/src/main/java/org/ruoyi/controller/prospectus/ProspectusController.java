package org.ruoyi.controller.prospectus;

import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.service.prospectus.ProspectusService;
import org.ruoyi.service.prospectus.ProspectusSkill;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.ruoyi.service.prospectus.ProspectusService.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/business/prospectus")
@SaCheckPermission("business:prospectus:use")
public class ProspectusController {
    private final ProspectusService service;

    @GetMapping("/models")
    public R<List<ModelOption>> models() {
        return R.ok(service.modelOptions());
    }

    @GetMapping("/skills")
    public R<List<ProspectusSkill.Choice>> skills() {
        return R.ok(service.skillChoices());
    }

    @GetMapping("/projects")
    public R<List<Summary>> list() {
        return R.ok(service.list());
    }

    @PostMapping("/projects")
    public R<Long> create(@RequestBody NewProject input) {
        return R.ok(service.create(input));
    }

    @GetMapping("/projects/{id}")
    public R<Detail> detail(@PathVariable long id) {
        return R.ok(service.detail(id));
    }

    @GetMapping("/projects/{id}/financial-data")
    public R<com.fasterxml.jackson.databind.JsonNode> financialData(@PathVariable long id) {
        return R.ok(service.financialData(id));
    }

    @PutMapping("/projects/{id}/model")
    public R<Void> model(@PathVariable long id, @RequestBody ChangeModel input) {
        service.changeModel(id, input);
        return R.ok();
    }

    @PostMapping(value = "/projects/{id}/materials", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Long> upload(@PathVariable long id, @RequestParam String kind, @RequestPart MultipartFile file) {
        return R.ok(service.upload(id, kind, file));
    }

    @DeleteMapping("/projects/{id}/materials/{material}")
    public R<Void> archive(@PathVariable long id, @PathVariable long material) {
        service.archive(id, material);
        return R.ok();
    }

    @PostMapping("/projects/{id}/materials/{material}/retry")
    public R<Void> retry(@PathVariable long id, @PathVariable long material) {
        service.retryMaterial(id, material);
        return R.ok();
    }

    @GetMapping("/projects/{id}/materials/{material}/download")
    public void download(@PathVariable long id, @PathVariable long material, HttpServletResponse response) throws IOException {
        service.downloadMaterial(id, material, response);
    }

    @PostMapping("/projects/{id}/generate")
    public R<Void> generate(@PathVariable long id, @RequestBody Rewrite input) {
        service.generate(id, input);
        return R.ok();
    }

    @PutMapping("/projects/{id}/chapters/{chapter}")
    public R<Void> edit(@PathVariable long id, @PathVariable String chapter, @RequestBody Edit input) {
        service.edit(id, chapter, input);
        return R.ok();
    }

    @PutMapping("/projects/{id}/chapters/{chapter}/review")
    public R<Void> review(@PathVariable long id, @PathVariable String chapter, @RequestBody Review input) {
        service.review(id, chapter, input);
        return R.ok();
    }

    public record BatchReview(int revision) { }

    @PutMapping("/projects/{id}/review")
    public R<Integer> reviewAll(@PathVariable long id, @RequestBody BatchReview input) {
        return R.ok(service.reviewAll(id, input.revision()));
    }

    @GetMapping("/projects/{id}/history")
    public R<java.util.List<ProspectusService.DraftVersion>> history(@PathVariable long id) {
        return R.ok(service.history(id));
    }

    @GetMapping("/projects/{id}/history/{version}")
    public R<ProspectusService.DraftPreview> historyDraft(@PathVariable long id, @PathVariable int version) {
        return R.ok(service.historicalDraft(id, version));
    }

    @GetMapping("/projects/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable long id,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Integer version) throws IOException {
        String disposition = ContentDisposition.attachment()
            .filename("募集说明书-" + id + ".docx", StandardCharsets.UTF_8).build().toString();
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, disposition)
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
            .body(service.export(id, version));
    }
}

