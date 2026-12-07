package common.msg;

// 강퇴된 사람에게만 보냄, 받으면 접속 화면으로 돌아감 (재접속 안 함)
public class Kicked extends Message {
    private static final long serialVersionUID = 1L;

    public String reason;

    public Kicked(String reason) {
        this.reason = reason;
    }

    @Override
    public String toString() {
        return "[강퇴] " + reason;
    }
}
