package common.msg;

import java.io.Serializable;

// VoteResult 안에 들어가는 칸 하나의 순위
public class RankInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    public String groupId;
    public String name;
    public int count; // 받은 표
    public int rank; // 표가 같으면 같은 순위

    public RankInfo(String groupId, String name, int count, int rank) {
        this.groupId = groupId;
        this.name = name;
        this.count = count;
        this.rank = rank;
    }

    @Override
    public String toString() {
        return rank + "위 " + name + " " + count + "표";
    }
}
