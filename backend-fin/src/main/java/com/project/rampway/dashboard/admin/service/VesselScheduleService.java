package com.project.rampway.dashboard.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.dashboard.admin.repository.VesselScheduleRepository;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.security.AdminRole;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VesselScheduleService {
    private final AdminScopeService scopes;
    private final VesselScheduleRepository repository;

    public VesselScheduleService(AdminScopeService scopes, VesselScheduleRepository repository) {
        this.scopes = scopes;
        this.repository = repository;
    }

    // 선박 관리자 권한과 활성 선박 배정을 모두 확인한다.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VesselScheduleRepository.Schedule schedule(long actor, LocalDate date, Long port, int page, int size) {
        if (scopes.role(actor) != AdminRole.VESSEL_MANAGER)
            throw new AdminRequestException(HttpStatus.FORBIDDEN, "DASHBOARD_FORBIDDEN", "선박 관리자 권한이 필요합니다.");
        return repository.schedule(actor, date, port, page, size);
    }
}
