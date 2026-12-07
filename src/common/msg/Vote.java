package common.msg;

// 칸 하나에 투표, 한 사람당 한 표
public class Vote extends Message {
    private static final long serialVersionUID = 1L;

    public String groupId;
    public String voterName; // 서버가 채움

    public Vote(String groupId) {
        this.groupId = groupId;
    }

    @Override
    public String toString() {
        return "[투표] " + groupId + " 칸에 투표";
    }
}
