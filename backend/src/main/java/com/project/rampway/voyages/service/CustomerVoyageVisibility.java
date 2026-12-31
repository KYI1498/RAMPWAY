package com.project.rampway.voyages.service;

import com.project.rampway.voyages.entity.Voyage;
import org.springframework.stereotype.Component;

// 항차 조회는 이름이나 상태 사유에 따른 별도 시연 구분을 사용하지 않는다.
@Component
public class CustomerVoyageVisibility {
    public boolean allowEstrDemo() {
        return true;
    }

    public boolean isHidden(Voyage voyage) {
        return false;
    }
}
