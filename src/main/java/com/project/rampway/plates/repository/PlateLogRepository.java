package com.project.rampway.plates.repository;

import com.project.rampway.plates.entity.PlateLog;
import org.springframework.data.jpa.repository.JpaRepository;

// plate_logs 영속 데이터에 접근한다.
public interface PlateLogRepository extends JpaRepository<PlateLog, Long> {
}
