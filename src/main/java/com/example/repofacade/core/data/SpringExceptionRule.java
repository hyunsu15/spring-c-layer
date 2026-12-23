package com.example.repofacade.core.data;

import static com.example.repofacade.core.data.DataExceptionRule.hasCause;
import static com.example.repofacade.core.data.DataExceptionRule.isConnectionFailure;
import static com.example.repofacade.core.data.DataExceptionRule.isDataAccessFailure;

import java.sql.SQLException;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.dao.InvalidDataAccessResourceUsageException;

/**
 * 일반 규칙 — 스프링 DataAccessException 계층(기술 무관) 분류. 회사·기술과 상관없이 항상 필요하다.
 *
 * 빈으로 등록하지 않는다. {@link ExceptionClassifier}가 등록된 규칙들 뒤에 직접 붙인다
 * — 스캔이나 설정에서 빠질 수 없고, 마지막의 SYSTEM_ERROR가 다른 규칙보다 먼저 적용되지도 않는다.
 * 분류를 회사에 맞게 바꿀 때도 여기를 고치지 않고 {@link DataExceptionRule} 빈을 더한다 (먼저 적용된다).
 */
final class SpringExceptionRule implements DataExceptionRule {

    @Override
    public DataResultStatus classify(RuntimeException e) {
        // 아래는 cause 체인도 본다 — DB 예외를 품었을 뿐인 업무 예외·버그가 rc로 바뀌지 않게 바깥 타입부터 확인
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

    /** 잘못된 SQL(BadSqlGrammarException, 하위 타입 TypeMismatch 등 포함)과 API 오용. */
    @Override
    public boolean isCodeBug(RuntimeException e) {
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
}
