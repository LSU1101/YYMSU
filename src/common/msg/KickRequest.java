package common.msg;

// 강퇴 요청 (방장만)
public class KickRequest extends Message {
    private static final long serialVersionUID = 1L;

    public String targetName;
    public String reason;

    public KickRequest(String targetName, String reason) {
        this.targetName = targetName;
        this.reason = reason;
    }

    @Override
    public String toString() {
        return "[강퇴요청] " + targetName + " (" + reason + ")";
    }
}
