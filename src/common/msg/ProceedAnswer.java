package common.msg;

// 방장의 답: true면 계속, false면 잠시 멈춤 (단계 타이머를 멈춤)
public class ProceedAnswer extends Message {
    private static final long serialVersionUID = 1L;

    public boolean proceed;

    public ProceedAnswer(boolean proceed) {
        this.proceed = proceed;
    }

    @Override
    public String toString() {
        return "[진행답변] " + proceed;
    }
}
