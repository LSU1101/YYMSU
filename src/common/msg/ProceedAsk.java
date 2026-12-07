package common.msg;

// 참가자가 자리 비움·연결 끊김·퇴장하면 서버가 방장에게만 "계속할까요?"
public class ProceedAsk extends Message {
    private static final long serialVersionUID = 1L;

    public String userName; // 상태가 바뀐 사람
    public String status;
    public String text;

    public ProceedAsk(String userName, String status, String text) {
        this.userName = userName;
        this.status = status;
        this.text = text;
    }

    @Override
    public String toString() {
        return "[진행확인] " + userName + " " + status + " " + text;
    }
}
