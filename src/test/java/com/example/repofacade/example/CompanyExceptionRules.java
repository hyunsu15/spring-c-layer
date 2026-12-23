package com.example.repofacade.example;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.PessimisticLockingFailureException;

import com.example.repofacade.core.data.DataExceptionRule;

/**
 * 예시 — 회사 예외 규칙 모음. 회사 패키지로 복사해서 규칙을 바꿔 쓴다.
 * 빈으로 등록되기만 하면(컴포넌트 스캔 또는 {@code @Import}) 파사드에 적용된다. ExceptionClassifier는 고치지 않는다.
 */
@Configuration(proxyBeanMethods = false)
public class CompanyExceptionRules {

    /** 락 대기 실패·데드락 → SQLBUSY. 이 규칙이 없으면 SYSTEM_ERROR다. */
    @Bean
    public DataExceptionRule lockRule() {
        return e -> e instanceof PessimisticLockingFailureException ? CompanyDataStatus.SQLBUSY : null;
    }
}
