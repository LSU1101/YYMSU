package common.msg;

// 연결 확인: 클라이언트가 2초마다 보내고 서버가 바로 돌려줌
// 5초 동안 아무것도 못 받으면 연결이 끊긴 것으로 봄
public class Heartbeat extends Message {
    private static final long serialVersionUID = 1L;

    @Override
    public String toString() {
        return "[하트비트]";
    }
}
