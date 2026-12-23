package com.example.repofacade.example;

import com.example.repofacade.core.ResultStatus;

/**
 * 예시 — 회사에만 있는 데이터 실패 상태. 회사 패키지로 복사해서 이름과 번호를 바꿔 쓴다.
 * 번호는 데이터 계층 대역(10~99)에서 DataResultStatus가 쓰지 않는 것을 고른다.
 * 호출부가 실제로 다르게 분기할 상태만 만든다.
 */
public enum CompanyDataStatus implements ResultStatus {

    SQLBUSY(40);   // 락 대기 실패, 데드락

    private final int code;

    CompanyDataStatus(int code) {
        this.code = code;
    }

    @Override
    public int code() {
        return code;
    }
}
