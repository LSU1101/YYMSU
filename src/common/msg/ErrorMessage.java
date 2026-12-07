package common.msg;

// 요청 실패 응답
// code: "NOT_JOINED", "BAD_REQUEST", "LOCK_DENIED", "WRONG_PHASE",
//       "NOT_HOST", "DUPLICATE_VOTE", "BANNED_WORD"
public class ErrorMessage extends Message {
    private static final long serialVersionUID = 1L;

    public String code;
    public String text;

    public ErrorMessage(String code, String text) {
        this.code = code;
        this.text = text;
    }

    @Override
    public String toString() {
        return "[오류] " + code + " " + text;
    }
}
