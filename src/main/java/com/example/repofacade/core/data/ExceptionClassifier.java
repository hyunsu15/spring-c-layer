package com.example.repofacade.core.data;

import java.util.List;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.example.repofacade.core.ResultStatus;

/**
 * 데이터 접근 예외 → 실패 상태 분류. 규칙({@link DataExceptionRule})을 순서대로 적용하고 로그를 남기기만 한다
 * — 어떤 예외가 어떤 상태인지는 모두 규칙에 있다. 분류를 더하거나 바꿀 때 이 클래스는 고치지 않는다.
 *
 * 원칙: C가 rc로 받던 것 — 데이터 상태(0건, 중복 등)와 DB 장애(연결 단절 등) — 만 DataResultWrapper로 바꾸고,
 * 코드가 원인인 실패(잘못된 SQL, 매핑 누락, 파라미터·결과 매핑 오류, NPE 등)는 그대로 던진다.
 * 이런 실패는 레거시에 없던, 전환하며 생긴 버그다. rc로 바꾸면 "조회오류도 정상 진행" 같은 레거시 분기에 묻힌다.
 *
 * 적용 순서: 빈으로 등록된 규칙(기술별·회사별, {@code @Order} 순) → 일반 규칙({@link SpringExceptionRule}).
 */
@Component
public class ExceptionClassifier {

    private static final Logger log = LoggerFactory.getLogger(ExceptionClassifier.class);

    private final List<DataExceptionRule> rules;

    public ExceptionClassifier(ObjectProvider<DataExceptionRule> registered) {
        // 일반 규칙은 항상 마지막 — 먼저 보면 기술별로 감싼 예외를 SYSTEM_ERROR로 뭉갠다
        this.rules = Stream.concat(registered.orderedStream(), Stream.of(new SpringExceptionRule())).toList();
    }

    /** 분류 가능하면 실패 DataResultWrapper를 반환하고, 아니면(버그 포함) 원래 예외를 다시 던진다. */
    public <T> DataResultWrapper<T> toResult(RuntimeException e) {
        ResultStatus status = statusOf(e);
        if (status == null) {
            throw e;
        }
        if (status == DataResultStatus.SYSTEM_ERROR) {
            log.error("[repo-facade] {} [{}]: {}", status.name(), CallSite.of(e), rootMessage(e), e);
        } else {
            log.warn("[repo-facade] {} [{}]: {}", status.name(), CallSite.of(e), rootMessage(e));
        }
        return DataResultWrapper.fail(status, rootMessage(e), e);
    }

    /** 첫 번째로 분류한 규칙의 상태. 코드 버그이거나 어느 규칙의 대상도 아니면 null. */
    private ResultStatus statusOf(RuntimeException e) {
        // 버그 판정이 먼저 — 한 규칙이라도 버그라고 하면 다른 규칙이 rc로 바꾸지 못한다
        for (DataExceptionRule rule : rules) {
            if (rule.isCodeBug(e)) {
                return null;
            }
        }
        for (DataExceptionRule rule : rules) {
            ResultStatus status = rule.classify(e);
            if (status != null) {
                return status;
            }
        }
        return null;
    }

    private String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getMessage();
    }
}
