package com.example.repofacade.core.data;

import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientConnectionException;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.transaction.TransactionException;

import com.example.repofacade.core.ResultStatus;

/**
 * 예외 분류 규칙 — 기술별·회사별 분류를 붙이는 확장점. {@link ExceptionClassifier}를 고치지 않고 여기에 붙인다.
 * 분류기는 이 규칙들을 일반 규칙({@link SpringExceptionRule} — 스프링 DataAccessException 계층)보다 먼저 적용한다
 * — 기술별 예외는 보통 스프링의 미분류 예외로 감싸여 오므로, 일반 규칙이 먼저 보면 SYSTEM_ERROR로 뭉개진다.
 *
 * 빈으로 등록하면 자동으로 적용된다. 여러 개면 {@code @Order} 순서.
 *
 * <p>공통 코드표({@link DataResultStatus})에 없는 상태가 필요하면 회사 코드표를 enum으로 만들어 돌려준다.
 * <pre>{@code
 * DataExceptionRule lockRule =
 *         e -> e instanceof PessimisticLockingFailureException ? CompanyDataStatus.SQLBUSY : null;
 * }</pre>
 */
@FunctionalInterface
public interface DataExceptionRule {

    /**
     * 분류할 수 있으면 실패 상태를, 이 규칙의 대상이 아니면 null(다음 규칙으로)을 돌려준다.
     * 일반 규칙보다 먼저 보므로 대상 타입을 좁게 잡는다 — {@code DataAccessException} 전체를 받으면 0건·중복까지 가로챈다.
     * 성공 상태를 돌려주면 IllegalArgumentException — DB 예외가 성공 결과로 바뀌는 것을 막는다.
     */
    ResultStatus classify(RuntimeException e);

    /**
     * 고칠 대상(코드 버그)이면 true — rc로 바꾸지 않고 그대로 던진다. {@link #classify}보다 먼저 본다.
     * 기술별 내부 오류(매핑 누락 등)는 스프링 예외로 감싸여 와서 일반 규칙만으로는 버그인지 알 수 없다.
     */
    default boolean isCodeBug(RuntimeException e) {
        return false;
    }

    /**
     * 데이터 접근 과정에서 나온 스프링 예외인가 — DAO 예외, 또는 트랜잭션 예외(람다가 부른 모듈이 새 트랜잭션을 열다 연결에
     * 실패한 경우). cause 체인을 보기 전에 이것부터 확인한다. 확인하지 않으면 DB 예외를 cause로 품었을 뿐인 다른 예외
     * — 실패 결과의 {@code value()}를 부른 IllegalStateException, 업무 예외 — 까지 rc로 바뀐다.
     * 사내 프레임워크가 DB 예외를 자기 타입으로 감싼다면, 그 타입을 분류하는 규칙을 빈으로 등록한다.
     */
    static boolean isDataAccessFailure(RuntimeException e) {
        return e instanceof DataAccessException || e instanceof TransactionException;
    }

    /**
     * 연결 획득 실패 또는 작업 중 연결 끊김. 타입이 아니라 cause 체인으로 본다
     * — 데이터 접근 기술에 따라 연결 획득 실패(CannotGetJdbcConnectionException)를 자기 예외로 감싸서 던진다.
     * 기술별 규칙도 쓴다: 연결 실패는 어느 단계(파라미터 세팅, 결과 읽기)에서 났든 코드 버그가 아니다.
     */
    static boolean isConnectionFailure(Throwable e) {
        return hasCause(e, DataAccessResourceFailureException.class)    // CannotGetJdbcConnectionException 포함
                || hasCause(e, RecoverableDataAccessException.class)
                || hasCause(e, SQLTransientConnectionException.class)     // 커넥션 풀 대기 시간 초과 등
                || hasCause(e, SQLNonTransientConnectionException.class)
                || hasCause(e, SQLRecoverableException.class);
    }

    /** cause 체인에 해당 타입이 있는지. 래핑된 예외 판별용. */
    static boolean hasCause(Throwable e, Class<? extends Throwable> type) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }
}
