package com.project.rampway.voyages.service;

import com.project.rampway.voyages.entity.Voyage;
import org.springframework.stereotype.Component;

// 고객 조회는 서버 프로파일과 관계없이 시연 항차를 제외한다.
@Component
public class CustomerVoyageVisibility {
    public boolean allowEstrDemo() {
        return false;
    }

    public boolean isHidden(Voyage voyage) {
        return voyage.isCustomerHidden();
    }
}
