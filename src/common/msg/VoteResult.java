package common.msg;

import java.util.Vector;

// 표가 많은 순서의 칸 목록, 투표할 때마다 서버가 전체에게 보냄
// voters로 내가 이미 투표했는지 알 수 있음
public class VoteResult extends Message {
    private static final long serialVersionUID = 1L;

    public Vector<RankInfo> ranking;
    public Vector<String> voters;

    public VoteResult(Vector<RankInfo> ranking, Vector<String> voters) {
        this.ranking = ranking;
        this.voters = voters;
    }

    @Override
    public String toString() {
        return "[투표결과] " + ranking + " (투표 " + voters.size() + "명)";
    }
}
