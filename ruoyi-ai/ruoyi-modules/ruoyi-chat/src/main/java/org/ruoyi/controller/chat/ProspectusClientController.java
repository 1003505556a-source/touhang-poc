package org.ruoyi.controller.chat;

import cn.dev33.satoken.annotation.SaCheckLogin;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.service.prospectus.ProspectusService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/chat/prospectus")
@SaCheckLogin
@RequiredArgsConstructor
public class ProspectusClientController {
    private final ProspectusService service;

    public record Create(String request) {}
    public record Generate(List<String> chapters) {}

    @GetMapping("/projects")
    public R<List<ProspectusService.Summary>> list() {
        return R.ok(service.clientProjects());
    }

    @PostMapping("/projects")
    public R<Long> create(@RequestBody Create input) {
        return R.ok(service.createClient(input.request()));
    }

    @GetMapping("/projects/{id}")
    public R<ProspectusService.ClientDetail> detail(@PathVariable long id) {
        return R.ok(service.clientDetail(id));
    }

    @PostMapping(value = "/projects/{id}/materials", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Long> upload(@PathVariable long id, @RequestPart MultipartFile file) {
        service.assertClientProject(id);
        return R.ok(service.upload(id, "SOURCE", file));
    }

    @PostMapping("/projects/{id}/materials/{material}/retry")
    public R<Void> retry(@PathVariable long id, @PathVariable long material) {
        service.assertClientProject(id);
        service.retryMaterial(id, material);
        return R.ok();
    }

    @DeleteMapping("/projects/{id}/materials/{material}")
    public R<Void> remove(@PathVariable long id, @PathVariable long material) {
        service.assertClientProject(id);
        service.archive(id, material);
        return R.ok();
    }

    @PostMapping("/projects/{id}/generate")
    public R<Void> generate(@PathVariable long id, @RequestBody(required = false) Generate input) {
        service.generateClient(id, input == null ? List.of() : input.chapters());
        return R.ok();
    }

    @GetMapping("/projects/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable long id) throws IOException {
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("定向募集说明书.docx", StandardCharsets.UTF_8).build().toString())
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
            .body(service.exportClient(id));
    }
}
