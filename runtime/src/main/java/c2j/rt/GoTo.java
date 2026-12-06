package c2j.rt;

/**
 * GO TO. 실행 중인 문단을 끝내고 가장 안쪽의 {@link CobolProgram#performRange} 가 대상 문단부터 이어서 실행하게 한다.
 * 제어 흐름 전용이라 스택 정보를 만들지 않는다.
 */
public final class GoTo extends RuntimeException {
    public final int target;

    public GoTo(int target) {
        super(null, null, false, false);
        this.target = target;
    }
}
