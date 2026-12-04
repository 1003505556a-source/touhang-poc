package org.ruoyi.controller.prospectus;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.ruoyi.common.core.domain.R;
import org.ruoyi.service.prospectus.ProspectusSkill;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/skill/prospectus")
@SaCheckPermission("skill:prospectus:manage")
public class ProspectusSkillController {
    private final ProspectusSkill skill;

    @GetMapping("/versions")
    public R<List<ProspectusSkill.Version>> versions() {
        return R.ok(skill.versions());
    }

    @PutMapping
    public R<ProspectusSkill.Version> save(@RequestBody ProspectusSkill.Edit edit) {
        return R.ok(skill.save(edit));
    }

    @PostMapping("/versions/{version}/rollback")
    public R<ProspectusSkill.Version> rollback(@PathVariable int version, @RequestParam int currentVersion) {
        return R.ok(skill.rollback(version, currentVersion));
    }
}

