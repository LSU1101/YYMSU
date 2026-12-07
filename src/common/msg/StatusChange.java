package common.msg;

// 내 상태 바꾸기: "ONLINE"(온라인), "AWAY"(자리 비움), "BUSY"(방해 금지)
// "DISCONNECTED"(오프라인)는 서버만 정함
public class StatusChange extends Message {
    private static final long serialVersionUID = 1L;

    public String status;

    public StatusChange(String status) {
        this.status = status;
    }

    @Override
    public String toString() {
        return "[상태] " + status;
    }
}
