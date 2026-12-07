package common.msg;

// 방장 권한 넘기기 (방장만)
public class HostTransfer extends Message {
    private static final long serialVersionUID = 1L;

    public String targetName;

    public HostTransfer(String targetName) {
        this.targetName = targetName;
    }

    @Override
    public String toString() {
        return "[방장넘기기] " + targetName;
    }
}
