package common.msg;

// 귓속말: 보낸 사람과 받는 사람 두 명에게만 전달
public class Whisper extends Message {
    private static final long serialVersionUID = 1L;

    public String targetName;
    public String senderName; // 서버가 채움
    public String text;

    public Whisper(String targetName, String senderName, String text) {
        this.targetName = targetName;
        this.senderName = senderName;
        this.text = text;
    }

    @Override
    public String toString() {
        return "[귓속말] " + senderName + " -> " + targetName + ": " + text;
    }
}
