package common.msg;

// [17] 진행 단계 (C -> S 방장만, S -> C 전체)
// C -> S: 방장이 바라는 상태를 보냄 (phase를 바꾸면 단계 이동, paused를 바꾸면 멈춤·재개)
// S -> C: 단계가 바뀌거나 멈춤·재개할 때, 그리고 타이머가 도는 동안 1초마다 전체에 보냄
// phase: "WRITE"(쓰기) -> "GROUP"(묶기) -> "VOTE"(투표) -> "RESULT"(결과)
public class PhaseChange extends Message {
    private static final long serialVersionUID = 1L;

    public String phase;
    public boolean paused; // 멈춤 여부
    public long endsAt; // 끝나는 시각 (서버 시계 기준, 멈춤이거나 타이머 없으면 0)
    public int remainSec; // 남은 초 (서버가 채움, 타이머 없는 단계면 -1)

    public PhaseChange(String phase, boolean paused) {
        this.phase = phase;
        this.paused = paused;
    }

    @Override
    public String toString() {
        return "[단계] " + phase + " 남은 " + remainSec + "초" + (paused ? " (멈춤)" : "");
    }
}
