package common.msg;

// 진행 단계: WRITE(쓰기) -> GROUP(묶기) -> VOTE(투표) -> RESULT(결과)
// 방장은 바라는 단계와 멈춤 여부를 보내고, 서버는 바뀔 때마다 전체에 보냄
// 남은 시간은 PC마다 시계가 달라서 끝나는 시각 대신 남은 초로 보냄 (-1이면 타이머 없음)
public class PhaseChange extends Message {
    private static final long serialVersionUID = 1L;

    public String phase;
    public boolean paused;
    public int remainSec = -1; // 방장이 보낼 때는 비워 둠

    public PhaseChange(String phase, boolean paused) {
        this.phase = phase;
        this.paused = paused;
    }

    @Override
    public String toString() {
        String text = "[단계] " + phase;
        if (remainSec >= 0) {
            text += " 남은 " + remainSec + "초";
        }
        if (paused) {
            text += " (멈춤)";
        }
        return text;
    }
}
