package com.example.repofacade.core.data;

import java.util.regex.Pattern;

/**
 * 실패한 파사드 호출이 어디였는지를 예외의 스택에서 읽는다 — 실패 로그용.
 * {@code com.x.OrderService.find(OrderService.java:31) -> selectById} (서비스 위치 -> 람다가 부른 메서드).
 *
 * 2건 이상·연결 실패는 예외 메시지에 SQL 이름이 없어서 메시지만으로는 어느 SQL인지 알 수 없다.
 * 데이터 접근 기술의 인터셉터로 SQL 이름을 기억해 두는 대신 스택을 쓰는 이유: 특정 라이브러리에 묶이지 않고,
 * 성공한 호출에는 아무 비용이 없다.
 */
final class CallSite {

    private static final Pattern LAMBDA = Pattern.compile("^lambda\\$(.+)\\$\\d+$");

    private CallSite() {
    }

    static String of(Throwable e) {
        // [0]이 가장 안쪽: 드라이버 … 매퍼 프록시, (람다 본문), 파사드 …, 서비스 …
        StackTraceElement[] stack = e.getStackTrace();
        int facade = 0;
        while (facade < stack.length && !isFacade(stack[facade])) {
            facade++;
        }
        int caller = facade;
        while (caller < stack.length && isFacade(stack[caller])) {
            caller++;
        }
        if (caller == stack.length) {
            return "호출 위치 모름";   // 스택이 없거나 파사드 밖에서 만들어진 예외
        }
        // 람다로 넘겼으면 람다 본문의 줄이 더 정확하다 (여러 줄 람다). 메서드 참조면 본문이 없어 파사드를 부른 줄을 쓴다
        int body = facade - 1;
        boolean lambda = body >= 0 && LAMBDA.matcher(stack[body].getMethodName()).matches();
        StackTraceElement site = lambda ? stack[body] : stack[caller];
        int callee = lambda ? body - 1 : body;

        String location = new StackTraceElement(site.getClassName(),
                LAMBDA.matcher(site.getMethodName()).replaceFirst("$1"),
                site.getFileName(), site.getLineNumber()).toString();
        return callee < 0 ? location : location + " -> " + stack[callee].getMethodName();
    }

    private static boolean isFacade(StackTraceElement frame) {
        return frame.getClassName().equals(DefaultRepoFacade.class.getName());
    }
}
