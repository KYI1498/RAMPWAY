package com.project.rampway.reservations.admin.service;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.reservations.admin.dto.ScaleStatus;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

// 담당 기항지 접근 권한을 확인한 뒤 계근기 사용 현황을 조회한다.
@Service
public class ScaleStatusService {
    private final AdminScopeService scopes;
    private final ScaleStatusQueries scales;

    public ScaleStatusService(AdminScopeService scopes, ScaleStatusQueries scales) {
        this.scopes = scopes;
        this.scales = scales;
    }

    // 기항지 접근 권한을 검사하고 담당 계근기 현황을 조회한다.
    @Transactional(readOnly = true)
    public List<ScaleStatus> list(long actor, long stop) {
        scopes.requireStop(actor, stop, false);
        return scales.list(stop);
    }
}
