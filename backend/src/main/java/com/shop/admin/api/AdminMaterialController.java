package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.sourcing.service.MaterialService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 부자재 마스터 API (4차). 협력사 메뉴(협력사, 자재)의 권한을 쓴다. 개인정보가 없다. 바꾼 일마다 작업 로그 1행 */
@RestController
@RequestMapping("/api/admin/materials")
public class AdminMaterialController {

    private static final String MENU = "SCM_SUPPLIER";

    private final MaterialService materials;
    private final AdminWorkLog workLog;

    public AdminMaterialController(MaterialService materials, AdminWorkLog workLog) {
        this.materials = materials;
        this.workLog = workLog;
    }

    public record RowVer(@NotNull Long rowVer) {}

    public record Stop(@NotNull Long rowVer, String reasonCd, String reason, Long substituteMaterialId) {}

    @GetMapping
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> list(@RequestParam(required = false) String kind, @RequestParam(required = false) String useYn, @RequestParam(required = false) String q,
                                    @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return materials.list(kind, useYn, q, page, size);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> get(@PathVariable long id) { return materials.get(id); }

    @Transactional
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody MaterialService.NewMaterial b) {
        return done(p, req, materials.register(b), "부자재 등록", Map.of());
    }

    @Transactional
    @PutMapping("/{id}")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> edit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody MaterialService.EditMaterial b) {
        materials.edit(id, b);
        return done(p, req, id, "부자재 수정", Map.of());
    }

    @Transactional
    @PostMapping("/{id}/stop")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> stop(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody Stop b) {
        materials.stop(id, b.rowVer(), b.reasonCd(), b.reason(), b.substituteMaterialId());
        return done(p, req, id, "부자재 사용 중지", Map.of("사유", b.reasonCd()));
    }

    @Transactional
    @PostMapping("/{id}/resume")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> resume(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody RowVer b) {
        materials.resume(id, b.rowVer());
        return done(p, req, id, "부자재 다시 사용", Map.of());
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, "SCM_MATERIAL", id, work, more);
        return materials.get(id);
    }
}
