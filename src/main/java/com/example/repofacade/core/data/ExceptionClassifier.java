package com.example.repofacade.core.data;

import static com.example.repofacade.core.data.DataExceptionRule.hasCause;
import static com.example.repofacade.core.data.DataExceptionRule.isConnectionFailure;
import static com.example.repofacade.core.data.DataExceptionRule.isDataAccessFailure;

import java.sql.SQLException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.dao.InvalidDataAccessResourceUsageException;
import org.springframework.stereotype.Component;

/**
 * 데이터 접근 예외 → DataResultStatus 분류.
 *
 * 원칙: C가 rc로 받던 것 — 데이터 상태(0건, 중복 등)와 DB 장애(연결 단절 등) — 만 DataResultWrapper로 바꾸고,
 * 코드가 원인인 실패(잘못된 SQL, 매핑 누락, 파라미터·결과 매핑 오류, NPE 등)는 그대로 던진다.
 * 이런 실패는 레거시에 없던, 전환하며 생긴 버그다. rc로 바꾸면 "조회오류도 정상 진행" 같은 레거시 분기에 묻힌다.
 *
 * 여기에는 스프링 DataAccessException 계층(기술 무관) 규칙만 둔다.
 * 기술별 규칙은 {@link DataExceptionRule} 빈으로 붙는다 (각 연동 패키지에서 등록).
 */
@Component
public class ExceptionClassifier {

    private static final Logger log = LoggerFactory.getLogger(ExceptionClassifier.class);

    private final List<DataExceptionRule> rules;

    public ExceptionClassifier(ObjectProvider<DataExceptionRule> rules) {
        this.rules = rules.orderedStream().toList();
    }

    /** 분류 가능하면 실패 DataResultWrapper를 반환하고, 아니면(버그 포함) 원래 예외를 다시 던진다. */
    public <T> DataResultWrapper<T> toResult(RuntimeException e) {
        DataResultStatus status = statusOf(e);
        if (status == null) {
            throw e;
        }
        if (status == DataResultStatus.SYSTEM_ERROR) {
            log.error("[repo-facade] {} [{}]: {}", status, CallSite.of(e), rootMessage(e), e);
        } else {
            log.warn("[repo-facade] {} [{}]: {}", status, CallSite.of(e), rootMessage(e));
        }
        return DataResultWrapper.fail(status, rootMessage(e), e);
    }

    private DataResultStatus statusOf(RuntimeException e) {
        // 버그 판정이 먼저 — 아래 규칙들(특히 마지막 SYSTEM_ERROR)이 버그를 rc로 바꾸기 전에 걸러낸다
        if (isCodeBug(e)) {
            return null;
        }
        // 기술별 규칙 먼저 — 래핑된 예외를 아래 일반 규칙이 SYSTEM_ERROR로 뭉개기 전에 판별
        for (DataExceptionRule rule : rules) {
            DataResultStatus status = rule.classify(e);
            if (status != null) {
                return status;
            }
        }
        // 여기부터는 cause 체인도 본다 — DB 예외를 품었을 뿐인 업무 예외·버그가 rc로 바뀌지 않게 바깥 타입부터 확인
        if (!isDataAccessFailure(e)) {
            return null;
        }
        // EmptyResult는 IncorrectResultSize의 하위 타입이라 먼저 봐야 한다 (아니면 0건이 SQLOVF가 된다)
        if (e instanceof EmptyResultDataAccessException) {
            return DataResultStatus.SQL_NO_DATA;
        }
        if (e instanceof IncorrectResultSizeDataAccessException) {
            return DataResultStatus.SQLOVF;
        }
        if (e instanceof DuplicateKeyException) {
            return DataResultStatus.SQLDUP;
        }
        if (isNotNullViolation(e)) {
            return DataResultStatus.SQLNULL;
        }
        if (isConnectionFailure(e)) {
            return DataResultStatus.SQLDISCON;
        }
        // 그 외 DB가 돌려준 오류. SQLException이 없는 트랜잭션 예외는 DB 오류가 아니라 트랜잭션 설정·사용 오류라 던진다
        if (e instanceof DataAccessException || hasCause(e, SQLException.class)) {
            return DataResultStatus.SYSTEM_ERROR;
        }
        return null;
    }

    /**
     * 고칠 대상(코드 버그)인가. 기술별 규칙의 판정 + 스프링 공통 규칙:
     * 잘못된 SQL(BadSqlGrammarException, 하위 타입 TypeMismatch 등 포함)과 API 오용.
     */
    private boolean isCodeBug(RuntimeException e) {
        for (DataExceptionRule rule : rules) {
            if (rule.isCodeBug(e)) {
                return true;
            }
        }
        return e instanceof InvalidDataAccessResourceUsageException
                || e instanceof InvalidDataAccessApiUsageException;
    }

    /**
     * NOT NULL 위반인가. DataIntegrityViolationException 타입으로 보지 않는다 — 스프링은 0으로 나누기, 숫자·날짜 변환 실패
     * (ORA-01722, ORA-01861), 외래키 위반까지 그 타입으로 바꾸므로 조회 오류가 SQLNULL이 된다.
     * Oracle은 SQLState가 표준(23502)이 아니라서 오류 번호로 본다: ORA-01400(INSERT), ORA-01407(UPDATE).
     */
    private static boolean isNotNullViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && ("23502".equals(sql.getSQLState())
                    || sql.getErrorCode() == 1400 || sql.getErrorCode() == 1407)) {
                return true;
            }
        }
        return false;
    }

    private String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getMessage();
    }
}
