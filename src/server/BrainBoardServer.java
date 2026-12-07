// 2271424 이상언
package server;

import common.msg.*;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.*;
import java.net.*;
import java.util.HashMap;
import java.util.Vector;

public class BrainBoardServer {
    private JFrame frame;
    private JButton connect;
    private JButton disconnect;
    private JButton exit;
    private JTextArea display;
    private Vector<String> logs = new Vector<String>(); // 지금까지의 로그 전부 (필터를 바꾸면 다시 표시)
    private JTextField filterInput; // 이 글자가 들어간 줄만 보기
    private JCheckBox hideHeartbeat;
    private JTextField bannedInput;
    private JLabel bannedLabel;
    private Vector<String> bannedWords = new Vector<String>();
    private int port;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private Vector<ClientHandler> users = new Vector<ClientHandler>();
    private BoardManager board = new BoardManager();
    private PhaseManager phase = new PhaseManager();
    private Thread timerThread; // 1초마다 남은 시간 줄이기
    private int userCount = 0; // userId 발급용 번호

    public BrainBoardServer(int port) {
        frame = new JFrame("BrainBoard Server");
        this.port = port;

        buildGUI();

        frame.setBounds(200, 100, 760, 560);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setVisible(true);
    }

    private void buildGUI() {
        frame.add(createSettingPanel(), BorderLayout.NORTH);
        frame.add(createDisplayPanel(), BorderLayout.CENTER);
        frame.add(createControlPanel(), BorderLayout.SOUTH);
    }

    // 위쪽: 로그 필터, 금지어 관리
    private JPanel createSettingPanel() {
        JPanel settingPanel = new JPanel();
        settingPanel.setLayout(new GridLayout(2, 1));

        JPanel filterPanel = new JPanel();
        filterPanel.setLayout(new FlowLayout(FlowLayout.LEFT));
        filterInput = new JTextField(15);
        JButton applyFilter = new JButton("적용");
        hideHeartbeat = new JCheckBox("하트비트 숨기기", true);

        ActionListener filterListener = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                refreshDisplay();
            }
        };
        filterInput.addActionListener(filterListener);
        applyFilter.addActionListener(filterListener);
        hideHeartbeat.addActionListener(filterListener);

        filterPanel.add(new JLabel("로그 필터 (이 글자가 들어간 줄만): "));
        filterPanel.add(filterInput);
        filterPanel.add(applyFilter);
        filterPanel.add(hideHeartbeat);

        JPanel bannedPanel = new JPanel();
        bannedPanel.setLayout(new FlowLayout(FlowLayout.LEFT));
        bannedInput = new JTextField(10);
        JButton addBanned = new JButton("추가");
        JButton removeBanned = new JButton("삭제");
        bannedLabel = new JLabel();

        addBanned.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String word = bannedInput.getText().trim();
                if (word.length() > 0 && !bannedWords.contains(word)) {
                    bannedWords.add(word);
                    printDisplay("금지어 추가 > " + word);
                }
                bannedInput.setText("");
                showBannedWords();
            }
        });

        removeBanned.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String word = bannedInput.getText().trim();
                if (bannedWords.removeElement(word)) {
                    printDisplay("금지어 삭제 > " + word);
                }
                bannedInput.setText("");
                showBannedWords();
            }
        });

        bannedPanel.add(new JLabel("금지어: "));
        bannedPanel.add(bannedInput);
        bannedPanel.add(addBanned);
        bannedPanel.add(removeBanned);
        bannedPanel.add(bannedLabel);

        bannedWords.add("바보");
        bannedWords.add("멍청이");
        showBannedWords();

        settingPanel.add(filterPanel);
        settingPanel.add(bannedPanel);

        return settingPanel;
    }

    private void showBannedWords() {
        bannedLabel.setText("   목록: " + bannedWords);
    }

    // 금지어가 들어 있으면 그 단어, 없으면 null
    private String findBannedWord(String text) {
        Vector<String> list = new Vector<String>(bannedWords); // 화면에서 바뀌는 중일 수 있어서 복사본으로
        for (int i = 0; i < list.size(); i++) {
            if (text.contains(list.get(i))) {
                return list.get(i);
            }
        }
        return null;
    }

    private JPanel createDisplayPanel() {
        JPanel displayPanel = new JPanel();
        displayPanel.setLayout(new BorderLayout());

        display = new JTextArea();
        display.setEditable(false);
        displayPanel.add(new JScrollPane(display), BorderLayout.CENTER);

        return displayPanel;
    }

    private JPanel createControlPanel() {
        JPanel controlPanel = new JPanel();
        controlPanel.setLayout(new GridLayout(1, 3));

        connect = new JButton("서버 시작");
        disconnect = new JButton("서버 종료");
        exit = new JButton("종료");

        connect.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                acceptThread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        startServer();
                    }
                });
                acceptThread.start();

                timerThread = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        runTimer();
                    }
                });
                timerThread.start();

                connect.setEnabled(false);
                disconnect.setEnabled(true);
                exit.setEnabled(false);
            }
        });

        disconnect.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                disconnect();

                connect.setEnabled(true);
                disconnect.setEnabled(false);
                exit.setEnabled(true);
            }
        });

        exit.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                disconnect();
                System.exit(0);
            }
        });

        disconnect.setEnabled(false);

        controlPanel.add(connect);
        controlPanel.add(disconnect);
        controlPanel.add(exit);

        return controlPanel;
    }

    private String getLocalAddr() {
        try {
            InetAddress local = InetAddress.getLocalHost();
            return local.getHostAddress();
        } catch (UnknownHostException e) {
            return "알 수 없음";
        }
    }

    private void startServer() {
        Socket clientSocket = null;

        try {
            serverSocket = new ServerSocket(port);
            printDisplay("서버가 시작되었습니다: " + getLocalAddr() + " (포트 " + port + ")");

            while (acceptThread == Thread.currentThread()) {
                clientSocket = serverSocket.accept();
                String cAddr = clientSocket.getInetAddress().getHostAddress();
                printDisplay("클라이언트가 연결되었습니다: " + cAddr);

                ClientHandler clientHandler = new ClientHandler(clientSocket);
                users.add(clientHandler);
                clientHandler.start();
            }
        } catch (SocketException e) {
            printDisplay("서버 소켓 종료");
        } catch (IOException e) {
            printDisplay("서버 오류> " + e.getMessage());
        }
    }

    private void disconnect() {
        timerThread = null;
        phase.reset(); // 다시 시작하면 쓰기 단계부터
        board.clear(); // 보드와 투표도 처음부터

        try {
            acceptThread = null;
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException e) {
            printDisplay("서버 소켓 닫기 오류> " + e.getMessage());
        }

        // 접속 중인 클라이언트 연결도 모두 닫기
        // 목록을 먼저 비워서 끊김 대기(오프라인) 상태로 남는 사람이 없게 함
        Vector<ClientHandler> list = new Vector<ClientHandler>(users);
        users.clear();
        for (int i = 0; i < list.size(); i++) {
            list.get(i).closeSocket();
        }
    }

    // 로그는 전부 저장해 두고, 필터에 맞는 줄만 화면에 표시
    private void printDisplay(String msg) {
        logs.add(msg);
        if (matchesFilter(msg)) {
            display.append(msg + "\n");
            display.setCaretPosition(display.getDocument().getLength());
        }
    }

    private boolean matchesFilter(String line) {
        if (hideHeartbeat.isSelected() && line.contains("[하트비트]")) {
            return false;
        }
        String word = filterInput.getText().trim();
        return word.length() == 0 || line.contains(word);
    }

    // 필터를 바꾸면 저장한 로그를 처음부터 다시 표시
    private void refreshDisplay() {
        display.setText("");
        Vector<String> list = new Vector<String>(logs);
        for (int i = 0; i < list.size(); i++) {
            if (matchesFilter(list.get(i))) {
                display.append(list.get(i) + "\n");
            }
        }
        display.setCaretPosition(display.getDocument().getLength());
    }

    // 입장해서 연결되어 있는 모든 사람에게 보내기 (ClientHandler와 타이머 스레드가 같이 씀)
    // 보내는 동안 누가 나갈 수 있어서 복사본으로 반복
    private void broadcastAll(Message msg) {
        printDisplay("방송 > " + msg);
        Vector<ClientHandler> list = new Vector<ClientHandler>(users);
        for (int i = 0; i < list.size(); i++) {
            ClientHandler c = list.get(i);
            if (c.userName != null && c.online) {
                c.send(msg);
            }
        }
    }

    // 단계가 바뀐 뒤 전체에 알리기
    private void announcePhase(String text) {
        // 투표·결과 단계에서는 카드를 못 옮기므로 잡혀 있던 카드는 모두 풀기
        if (!phase.canMoveCard()) {
            Vector<IdeaCard> unlocked = board.unlockEveryone();
            for (int i = 0; i < unlocked.size(); i++) {
                broadcastAll(unlocked.get(i));
            }
        }
        broadcastAll(new ActivityLog(text));
        broadcastAll(phase.makeMessage());

        // 투표 단계: 0표 순위로 투표 시작, 결과 단계: 최종 순위와 선정 주제
        if (phase.isVoting() || phase.isResult()) {
            VoteResult result = board.makeVoteResult();
            broadcastAll(result);
            if (phase.isResult()) {
                broadcastAll(new ActivityLog(makeTopicText(result)));
            }
        }
    }

    // 1위 칸이 선정 주제 (표가 같으면 공동 1위)
    private String makeTopicText(VoteResult result) {
        String names = "";
        int count = 0;

        for (int i = 0; i < result.ranking.size(); i++) {
            RankInfo r = result.ranking.get(i);
            if (r.rank == 1 && r.count > 0) {
                if (names.length() > 0) {
                    names += ", ";
                }
                names += "'" + r.name + "'";
                count = r.count;
            }
        }

        if (count == 0) {
            return "투표가 없어 주제를 정하지 못했습니다.";
        }
        return "선정된 주제: " + names + " (" + count + "표)";
    }

    // 1초마다 남은 시간을 줄이고, 다 되면 다음 단계로
    // 매초 보내지는 않음 (남은 시간은 클라이언트가 직접 셈)
    private void runTimer() {
        while (timerThread == Thread.currentThread()) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }

            if (phase.tick()) {
                printDisplay("시간 종료 > '" + phase.getName() + "' 단계로 넘어감");
                announcePhase("시간이 다 되어 '" + phase.getName() + "' 단계로 넘어갑니다.");
            }
            unlockExpiredCards();
            checkConnections();
        }
    }

    // [16] 잡고 5초 동안 옮기지 않은 카드는 잠금 해제 (드래그를 놓지 않고 멈춘 경우)
    private void unlockExpiredCards() {
        Vector<IdeaCard> expired = board.unlockExpired();
        for (int i = 0; i < expired.size(); i++) {
            IdeaCard card = expired.get(i);
            printDisplay("자동 잠금 해제 > " + card.cardId + " '" + card.text + "' (5초 지남)");
            broadcastAll(card); // 잠금 풀린 카드
            broadcastAll(new ActivityLog("'" + card.text + "' 카드를 5초 동안 옮기지 않아 잠금이 풀렸습니다."));
        }
    }

    // [21] 5초 동안 아무것도 안 온 연결은 끊고, 60초 안에 다시 안 들어온 사람은 퇴장
    private void checkConnections() {
        long now = System.currentTimeMillis();
        Vector<ClientHandler> list = new Vector<ClientHandler>(users);

        for (int i = 0; i < list.size(); i++) {
            ClientHandler c = list.get(i);
            if (c.userName == null) {
                continue;
            }
            if (c.online && now - c.lastHeard > 5000) {
                printDisplay(c.userName + " 응답 없음 (5초) > 연결 끊음");
                c.closeSocket(); // 받는 스레드가 끊김으로 처리 → goOffline()
            } else if (!c.online && now - c.offlineSince > 60000) {
                printDisplay(c.userName + " 60초 동안 재접속 없음 > 퇴장 처리");
                c.removeUser();
            }
        }
    }

    // 입장을 마친 사람들의 목록 만들기 (끊김 대기 중인 사람은 DISCONNECTED)
    private UserListUpdate makeUserList() {
        Vector<UserInfo> list = new Vector<UserInfo>();

        for (int i = 0; i < users.size(); i++) {
            ClientHandler c = users.get(i);
            if (c.userName != null) {
                String status = c.status;
                if (!c.online) {
                    status = "DISCONNECTED";
                }
                list.add(new UserInfo(c.userName, c.host, status));
            }
        }
        return new UserListUpdate(list);
    }

    // 입장한 사람을 이름으로 찾기
    private ClientHandler findByName(String name) {
        for (int i = 0; i < users.size(); i++) {
            ClientHandler c = users.get(i);
            if (c.userName != null && c.userName.equals(name)) {
                return c;
            }
        }
        return null;
    }

    private String statusName(String status) {
        if ("AWAY".equals(status)) {
            return "자리 비움";
        }
        if ("BUSY".equals(status)) {
            return "방해 금지";
        }
        if ("DISCONNECTED".equals(status)) {
            return "오프라인";
        }
        return "온라인";
    }

    // [29] 방장에게 회의를 계속할지 묻기 (본인이 방장이면 묻지 않음)
    private void askHost(String name, String status, String text) {
        for (int i = 0; i < users.size(); i++) {
            ClientHandler c = users.get(i);
            if (c.host && c.online && !c.userName.equals(name)) {
                c.sendMessage(new ProceedAsk(name, status, text));
                return;
            }
        }
    }

    // 재접속 토큰으로 예전 연결 찾기
    private ClientHandler findByToken(String token) {
        for (int i = 0; i < users.size(); i++) {
            ClientHandler c = users.get(i);
            if (token.equals(c.sessionToken)) {
                return c;
            }
        }
        return null;
    }

    // 입장을 마친 사람 수
    private int joinedCount() {
        int count = 0;

        for (int i = 0; i < users.size(); i++) {
            if (users.get(i).userName != null) {
                count++;
            }
        }
        return count;
    }

    // 이름 확인 → 방장 정하기 → 등록을 한 번에 (synchronized)
    // 두 사람이 같은 이름으로 동시에 들어오면 둘 다 확인을 통과할 수 있어서 한 명씩 처리
    private synchronized boolean registerUser(ClientHandler c, String name) {
        if (isNameUsed(name)) {
            return false;
        }
        userCount++;
        c.userId = "U" + userCount;
        c.host = (joinedCount() == 0); // 첫 입장자가 방장
        c.userName = name;
        return true;
    }

    // 이미 쓰고 있는 이름인지
    private boolean isNameUsed(String name) {
        for (int i = 0; i < users.size(); i++) {
            if (name.equals(users.get(i).userName)) {
                return true;
            }
        }
        return false;
    }

    private class ClientHandler extends Thread {
        private Socket clientSocket;
        private ObjectOutputStream out;
        private ObjectInputStream in;
        private String userId; // 입장 전에는 null
        private String userName; // 입장 전에는 null
        private boolean host = false;
        private String sessionToken; // 재접속할 때 같은 사람인지 확인
        private boolean online = true; // false면 연결이 끊겨 재접속을 기다리는 중
        private long lastHeard = System.currentTimeMillis(); // 마지막으로 무언가 받은 시각
        private long offlineSince; // 끊긴 시각
        private boolean replaced = false; // 재접속한 새 연결이 이 사람을 이어받음
        private String status = "ONLINE"; // 본인이 고른 상태 (ONLINE, AWAY, BUSY)
        private boolean kicked = false; // 방장이 내보냄 → 재접속 기다리지 않고 바로 퇴장

        public ClientHandler(Socket clientSocket) {
            this.clientSocket = clientSocket;
        }

        private void receiveMessages(Socket cs) {
            boolean lost = true; // 정상 종료가 아니면 끊김으로 봄

            try {
                // 출력 스트림을 먼저 만들고 flush (양쪽이 입력 스트림부터 만들면 서로 기다리며 멈춤)
                out = new ObjectOutputStream(new BufferedOutputStream(cs.getOutputStream()));
                out.flush();
                in = new ObjectInputStream(new BufferedInputStream(cs.getInputStream()));

                while (true) {
                    Message msg = (Message) in.readObject();
                    lastHeard = System.currentTimeMillis();
                    printDisplay("수신 < " + who() + ": " + msg);

                    // [21] 연결 확인은 바로 돌려줌
                    if (msg instanceof Heartbeat) {
                        sendMessage(new Heartbeat());
                        continue;
                    }

                    // 입장 전에는 JoinRequest만 받기
                    if (userName == null) {
                        if (msg instanceof JoinRequest) {
                            boolean ok = handleJoin((JoinRequest) msg);
                            if (!ok) {
                                break; // 입장 실패면 연결 종료
                            }
                        } else {
                            sendMessage(new ErrorMessage("NOT_JOINED", "먼저 입장해야 합니다."));
                        }
                        continue;
                    }

                    msg.senderId = userId; // 보낸 사람은 서버가 덮어씀

                    if (msg instanceof ChatMessage) {
                        handleChat((ChatMessage) msg);
                    } else if (msg instanceof IdeaCard) {
                        handleCard((IdeaCard) msg);
                    } else if (msg instanceof Group) {
                        handleGroup((Group) msg);
                    } else if (msg instanceof LockRequest) {
                        handleLock((LockRequest) msg);
                    } else if (msg instanceof CardMove) {
                        handleMove((CardMove) msg);
                    } else if (msg instanceof PhaseChange) {
                        handlePhase((PhaseChange) msg);
                    } else if (msg instanceof Vote) {
                        handleVote((Vote) msg);
                    } else if (msg instanceof StatusChange) {
                        handleStatus((StatusChange) msg);
                    } else if (msg instanceof ProceedAnswer) {
                        handleProceed((ProceedAnswer) msg);
                    } else if (msg instanceof HostTransfer) {
                        handleHostTransfer((HostTransfer) msg);
                    } else if (msg instanceof KickRequest) {
                        handleKick((KickRequest) msg);
                    } else if (msg instanceof Whisper) {
                        handleWhisper((Whisper) msg);
                    } else {
                        sendMessage(new ErrorMessage("BAD_REQUEST", "아직 처리하지 않는 요청입니다."));
                    }
                }
            } catch (EOFException e) {
                // 상대가 소켓을 정상적으로 닫음 = 접속 끊기 버튼, 창 닫기
                printDisplay(who() + " 연결 종료");
                lost = false;
            } catch (IOException e) {
                // 응답 없음으로 서버가 끊었거나 네트워크 문제 → 재접속 기다림
                printDisplay(who() + " 연결 끊김> " + e.getMessage());
            } catch (ClassNotFoundException e) {
                printDisplay("객체 읽기 오류> " + e.getMessage());
                lost = false;
            } finally {
                if (replaced) {
                    printDisplay(who() + " 예전 연결 정리 (새 연결이 이어받음)");
                } else if (lost && !kicked && userName != null && users.contains(this)) {
                    goOffline();
                } else {
                    removeUser();
                }
                closeSocket();
            }
        }

        // [2] 입장 요청 처리, 성공하면 true
        private boolean handleJoin(JoinRequest req) {
            if (req.sessionToken != null) {
                return handleRejoin(req.sessionToken);
            }

            String name = req.userName;
            if (name != null) {
                name = name.trim();
            }

            if (name == null || name.length() == 0 || name.length() > 20) {
                sendMessage(new JoinResult(false, null, null, false, "이름은 1~20자로 입력하세요."));
                return false;
            }
            if (!registerUser(this, name)) {
                sendMessage(new JoinResult(false, null, null, false, "이미 사용 중인 이름입니다."));
                return false;
            }

            sessionToken = userId + "-" + System.currentTimeMillis();

            // [3] 본인에게 입장 성공, 재접속할 때 쓸 토큰도 같이
            sendMessage(new JoinResult(true, userId, sessionToken, host, null));
            sendBoard();

            // [5][7] 전체에 입장 안내와 접속자 목록
            broadcasting(new ChatMessage("SERVER", userName + "님이 입장했습니다."));
            broadcasting(makeUserList());
            printDisplay("새 참가자: " + userName + " / 현재 참가자 수: " + joinedCount());
            return true;
        }

        // [22] 재접속: 토큰이 맞으면 예전 연결의 이름·방장 여부를 이어받음
        private boolean handleRejoin(String token) {
            ClientHandler old = findByToken(token);
            if (old == null) {
                // 60초가 지나 퇴장 처리됐거나 서버가 다시 시작됨 → 클라이언트가 새로 입장
                sendMessage(new JoinResult(false, null, null, false, "세션이 만료되었습니다."));
                return false;
            }

            // 서버가 아직 끊김을 모르는 예전 연결이면 조용히 닫기
            old.replaced = true;
            users.removeElement(old);
            if (old.online) {
                old.closeSocket();
            }

            userId = old.userId;
            userName = old.userName;
            host = old.host;
            sessionToken = old.sessionToken;
            status = old.status;

            // 끊긴 사이에 잡고 있던 카드가 있으면 풀기
            Vector<IdeaCard> unlocked = board.unlockAll(userName);
            for (int i = 0; i < unlocked.size(); i++) {
                broadcasting(unlocked.get(i));
            }

            sendMessage(new JoinResult(true, userId, sessionToken, host, null));
            sendBoard();

            broadcasting(new ActivityLog(userName + "님이 다시 연결되었습니다."));
            broadcasting(makeUserList());
            printDisplay("재접속: " + userName);
            return true;
        }

        // 입장 직후 본인에게 지금까지의 칸·카드·단계·투표 보내기
        private void sendBoard() {
            for (int i = 0; i < board.groups.size(); i++) {
                sendMessage(board.groups.get(i));
            }
            for (int i = 0; i < board.cards.size(); i++) {
                sendMessage(board.cards.get(i));
            }
            sendMessage(phase.makeMessage()); // 지금 단계와 남은 시간
            if (phase.isVoting() || phase.isResult()) {
                sendMessage(board.makeVoteResult()); // 지금까지의 투표 순위
            }
        }

        // [9] 채팅: 보낸 사람 이름을 붙여 전체에 전달
        private void handleChat(ChatMessage msg) {
            if (msg.text == null || msg.text.trim().length() == 0) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "빈 메시지는 보낼 수 없습니다."));
                return;
            }
            if (sendBanned(msg.text)) {
                return;
            }
            msg.senderName = userName;
            broadcasting(msg);
        }

        // 금지어가 있으면 보낸 사람에게 BANNED_WORD를 보내고 true
        private boolean sendBanned(String text) {
            String word = findBannedWord(text);
            if (word == null) {
                return false;
            }
            sendMessage(new ErrorMessage("BANNED_WORD", "금지어('" + word + "')가 들어 있어 보낼 수 없습니다."));
            return true;
        }

        // [10][11] 카드 등록: 번호를 붙여 미분류 칸에 넣고 전체에 전달
        private void handleCard(IdeaCard req) {
            if (!phase.canAddCard()) {
                sendMessage(new ErrorMessage("WRONG_PHASE", "카드는 쓰기 단계에서만 등록할 수 있습니다."));
                return;
            }
            if (req.text == null || req.text.trim().length() == 0) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "카드 내용을 입력하세요."));
                return;
            }
            if (sendBanned(req.text)) {
                return;
            }

            IdeaCard card = board.addCard(req.text.trim(), userName);
            broadcasting(card);
            broadcasting(new ActivityLog(userName + "님이 '" + card.text + "' 카드를 추가함"));
        }

        // [12] 칸 만들기: 번호를 붙여 전체에 전달
        private void handleGroup(Group req) {
            if (!phase.canMoveCard()) {
                sendMessage(new ErrorMessage("WRONG_PHASE", "칸은 쓰기·묶기 단계에서만 만들 수 있습니다."));
                return;
            }
            if (req.name == null || req.name.trim().length() == 0) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "칸 이름을 입력하세요."));
                return;
            }
            if (sendBanned(req.name)) {
                return;
            }

            Group group = board.addGroup(req.name.trim(), userName);
            broadcasting(group);
            broadcasting(new ActivityLog(userName + "님이 '" + group.name + "' 칸을 만듦"));
        }

        // [13][14] 카드 잠금·잠금 해제
        private void handleLock(LockRequest req) {
            IdeaCard card = board.findCard(req.cardId);
            if (card == null) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "없는 카드입니다."));
                return;
            }

            if ("UNLOCK".equals(req.action)) {
                if (board.unlock(card, userName)) {
                    broadcasting(card); // 잠금 풀린 카드
                }
                return;
            }

            // 잠금 해제는 언제나 되고, 잠금은 쓰기·묶기 단계에서만
            if (!phase.canMoveCard()) {
                sendMessage(new ErrorMessage("WRONG_PHASE", "카드는 쓰기·묶기 단계에서만 옮길 수 있습니다."));
                return;
            }

            // 잠금: 먼저 잡은 한 명만 성공
            boolean granted = board.lock(card, userName);
            LockResult result = new LockResult(card.cardId, granted, card.lockedBy);
            result.requestId = req.requestId;
            sendMessage(result);

            if (granted) {
                broadcasting(card); // 잠긴 카드 (lockedBy가 채워짐)
                broadcasting(new ActivityLog(userName + "님이 '" + card.text + "' 카드를 잡음"));
            }
        }

        // [15] 카드 이동: 잠근 사람만 옮길 수 있음
        private void handleMove(CardMove req) {
            IdeaCard card = board.findCard(req.cardId);
            if (card == null || !board.groupExists(req.toGroupId)) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "없는 카드나 칸입니다."));
                return;
            }

            // 끄는 도중에 투표 단계로 넘어간 경우: 이동은 거절하고 잡은 카드는 풀기
            if (!phase.canMoveCard()) {
                sendMessage(new ErrorMessage("WRONG_PHASE", "카드는 쓰기·묶기 단계에서만 옮길 수 있습니다."));
                if (board.unlock(card, userName)) {
                    broadcasting(card);
                }
                return;
            }

            boolean moved = board.move(card, req, userName);
            if (!moved) {
                sendMessage(new ErrorMessage("LOCK_DENIED", "먼저 카드를 잡아야 옮길 수 있습니다."));
                return;
            }

            // req의 fromGroupId, toIndex는 move()에서 실제 값으로 바뀜
            broadcasting(req);
            broadcasting(card); // 잠금 풀린 카드
            broadcasting(new ActivityLog(userName + "님이 '" + card.text + "' 카드를 '" + board.groupName(card.groupId) + "' 칸으로 옮김"));
        }

        // [17] 단계 바꾸기, 타이머 시작·멈춤 (방장만)
        private void handlePhase(PhaseChange req) {
            if (!host) {
                sendMessage(new ErrorMessage("NOT_HOST", "방장만 단계를 바꿀 수 있습니다."));
                return;
            }

            String result = phase.change(req.phase, req.paused);
            if (result == null) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "없는 단계입니다."));
                return;
            }
            if (result.length() == 0) {
                return; // 바뀐 것이 없음
            }
            announcePhase(userName + "님이 " + result);
        }

        // [18][19] 투표: 투표 단계에서 한 사람당 한 표, 받을 때마다 전체에 순위
        private void handleVote(Vote req) {
            if (!phase.isVoting()) {
                sendMessage(new ErrorMessage("WRONG_PHASE", "투표는 투표 단계에서만 할 수 있습니다."));
                return;
            }

            req.voterName = userName; // 투표한 사람은 서버가 채움
            String error = board.addVote(req);
            if ("BAD_REQUEST".equals(error)) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "없는 칸입니다."));
                return;
            }
            if ("DUPLICATE_VOTE".equals(error)) {
                sendMessage(new ErrorMessage("DUPLICATE_VOTE", "이미 투표했습니다."));
                return;
            }

            broadcasting(new ActivityLog(userName + "님이 투표했습니다."));
            broadcasting(board.makeVoteResult());
        }

        // [28] 내 상태 바꾸기, 자리 비움이면 방장에게 진행 여부 묻기
        private void handleStatus(StatusChange req) {
            if (!"ONLINE".equals(req.status) && !"AWAY".equals(req.status) && !"BUSY".equals(req.status)) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "없는 상태입니다."));
                return;
            }

            status = req.status;
            broadcasting(new ActivityLog(userName + "님이 '" + statusName(status) + "' 상태로 바꿈"));
            broadcasting(makeUserList());

            if ("AWAY".equals(status)) {
                askHost(userName, status, userName + "님이 자리를 비웠습니다. 회의를 계속할까요?");
            }
        }

        // [30] 방장의 답: 계속 또는 잠시 멈춤(단계 타이머 멈춤)
        private void handleProceed(ProceedAnswer req) {
            if (!host) {
                sendMessage(new ErrorMessage("NOT_HOST", "방장만 답할 수 있습니다."));
                return;
            }

            if (req.proceed) {
                broadcasting(new ActivityLog("방장 " + userName + "님이 회의를 계속하기로 했습니다."));
                return;
            }
            broadcasting(new ActivityLog("방장 " + userName + "님이 회의를 잠시 멈췄습니다."));
            if (phase.pause()) {
                broadcasting(phase.makeMessage()); // 돌던 타이머가 멈춤
            }
        }

        // [31] 방장 권한 넘기기
        private void handleHostTransfer(HostTransfer req) {
            if (!host) {
                sendMessage(new ErrorMessage("NOT_HOST", "방장만 권한을 넘길 수 있습니다."));
                return;
            }
            ClientHandler target = findByName(req.targetName);
            if (target == null || target == this || !target.online) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "넘길 수 없는 사람입니다."));
                return;
            }

            host = false;
            target.host = true;
            broadcasting(new ActivityLog(userName + "님이 " + target.userName + "님에게 방장을 넘겼습니다."));
            broadcasting(makeUserList());
        }

        // [32][33] 강퇴: 대상에게 Kicked를 보내고 연결을 끊음 → 바로 퇴장 처리
        private void handleKick(KickRequest req) {
            if (!host) {
                sendMessage(new ErrorMessage("NOT_HOST", "방장만 강퇴할 수 있습니다."));
                return;
            }
            ClientHandler target = findByName(req.targetName);
            if (target == null || target == this) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "강퇴할 수 없는 사람입니다."));
                return;
            }

            String reason = req.reason;
            if (reason == null || reason.trim().length() == 0) {
                reason = "방장이 내보냈습니다.";
            }

            target.kicked = true;
            if (target.online) {
                target.sendMessage(new Kicked(reason));
                target.closeSocket(); // 그 사람의 받는 스레드가 끝나면서 removeUser()
            } else {
                target.removeUser(); // 끊겨서 기다리던 사람은 바로 정리
            }
        }

        // [34] 귓속말: 받는 사람과 보낸 사람에게만
        private void handleWhisper(Whisper msg) {
            if (msg.text == null || msg.text.trim().length() == 0) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "빈 귓속말은 보낼 수 없습니다."));
                return;
            }
            if (sendBanned(msg.text)) {
                return;
            }
            ClientHandler target = findByName(msg.targetName);
            if (target == null || target == this || !target.online) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "귓속말을 보낼 수 없는 사람입니다."));
                return;
            }

            msg.senderName = userName;
            target.sendMessage(msg);
            sendMessage(msg);
        }

        // [21] 연결이 끊김: 바로 내보내지 않고 60초 동안 재접속을 기다림
        private void goOffline() {
            online = false;
            offlineSince = System.currentTimeMillis();

            // [16] 끊긴 사람이 잡고 있던 카드는 바로 잠금 해제
            Vector<IdeaCard> unlocked = board.unlockAll(userName);
            for (int i = 0; i < unlocked.size(); i++) {
                broadcasting(unlocked.get(i));
            }

            broadcasting(new ActivityLog(userName + "님의 연결이 끊겼습니다. 60초 안에 돌아오지 않으면 퇴장합니다."));
            broadcasting(makeUserList()); // 목록에 오프라인으로 표시
            askHost(userName, "DISCONNECTED", userName + "님의 연결이 끊겼습니다. 회의를 계속할까요?");
        }

        // [6][7] 퇴장 처리
        private void removeUser() {
            if (!users.removeElement(this)) {
                return; // 이미 목록에서 빠짐 (서버 종료 등)
            }

            if (userName == null) {
                return; // 입장 전에 나간 경우는 안내 없음
            }

            // [16] 나간 사람이 잡고 있던 카드는 잠금 해제
            Vector<IdeaCard> unlocked = board.unlockAll(userName);
            for (int i = 0; i < unlocked.size(); i++) {
                broadcasting(unlocked.get(i));
            }

            // 방장이 나가면 연결되어 있는 사람 중 첫 번째가 방장
            if (host) {
                for (int i = 0; i < users.size(); i++) {
                    ClientHandler c = users.get(i);
                    if (c.userName != null && c.online) {
                        c.host = true;
                        broadcasting(new ActivityLog(c.userName + "님이 방장이 되었습니다."));
                        break;
                    }
                }
            }

            if (kicked) {
                broadcasting(new ChatMessage("SERVER", userName + "님이 강퇴되었습니다."));
            } else {
                broadcasting(new ChatMessage("SERVER", userName + "님이 나갔습니다."));
            }
            broadcasting(makeUserList());
            printDisplay(userName + " 퇴장. 현재 참가자 수: " + joinedCount());

            // 방장이 직접 내보낸 경우가 아니면 남은 방장에게 진행 여부 묻기
            if (!kicked) {
                askHost(userName, "LEFT", userName + "님이 나갔습니다. 회의를 계속할까요?");
            }
        }

        // 로그에 표시할 이름 (입장 전에는 이름이 없음)
        private String who() {
            if (userName == null) {
                return "(입장 전)";
            }
            return userName;
        }

        private void closeSocket() {
            try {
                clientSocket.close();
            } catch (IOException e) {
                printDisplay("서버 닫기 오류> " + e.getMessage());
            }
        }

        // 실제로 스트림에 쓰는 부분
        // 여러 스레드가 같은 out에 동시에 쓰면 객체가 섞이므로 synchronized
        private synchronized void send(Message msg) {
            try {
                out.writeObject(msg);
                out.flush();
                out.reset(); // 같은 객체를 값만 바꿔 다시 보낼 때 새 값이 가도록
            } catch (IOException e) {
                printDisplay("클라이언트 전송 오류> " + e.getMessage());
            }
        }

        // 이 사람에게만 보내기
        private void sendMessage(Message msg) {
            printDisplay("송신 > " + who() + ": " + msg);
            send(msg);
        }

        // 입장한 모든 사람에게 보내기
        private void broadcasting(Message msg) {
            broadcastAll(msg);
        }

        @Override
        public void run() {
            receiveMessages(clientSocket);
        }
    }

    // 보드 상태 보관 (ScoreManager처럼 내부 클래스)
    // 여러 ClientHandler 스레드가 동시에 부르므로 바꾸는 메서드는 synchronized
    // → 두 사람이 같은 카드를 동시에 잡아도 한 명만 성공
    private class BoardManager {
        private Vector<Group> groups = new Vector<Group>();
        private Vector<IdeaCard> cards = new Vector<IdeaCard>(); // 이 순서가 칸 안의 카드 순서
        private int cardCount = 0; // cardId 발급용 번호
        private int groupCount = 0; // groupId 발급용 번호
        private Vector<Vote> votes = new Vector<Vote>(); // 받은 표 (한 사람당 하나)
        private HashMap<String, Long> lockTimes = new HashMap<String, Long>(); // cardId → 잡은 시각

        // 서버를 다시 시작할 때 비우기
        public synchronized void clear() {
            groups.clear();
            cards.clear();
            votes.clear();
            lockTimes.clear();
            cardCount = 0;
            groupCount = 0;
        }

        // 표 하나 넣기, 성공이면 null, 실패면 오류 코드
        public synchronized String addVote(Vote vote) {
            if (vote.groupId == null || groupName(vote.groupId) == null) {
                return "BAD_REQUEST"; // 미분류나 없는 칸
            }
            for (int i = 0; i < votes.size(); i++) {
                if (votes.get(i).voterName.equals(vote.voterName)) {
                    return "DUPLICATE_VOTE";
                }
            }
            votes.add(vote);
            return null;
        }

        // 칸별 표를 세어 많은 순서로 정렬한 순위 만들기
        public synchronized VoteResult makeVoteResult() {
            Vector<RankInfo> ranking = new Vector<RankInfo>();

            for (int i = 0; i < groups.size(); i++) {
                Group g = groups.get(i);
                int count = 0;
                for (int j = 0; j < votes.size(); j++) {
                    if (votes.get(j).groupId.equals(g.groupId)) {
                        count++;
                    }
                }

                // 표가 더 많은 칸 앞에 끼워 넣기 (같으면 먼저 만든 칸이 앞)
                int position = ranking.size();
                for (int j = 0; j < ranking.size(); j++) {
                    if (ranking.get(j).count < count) {
                        position = j;
                        break;
                    }
                }
                ranking.add(position, new RankInfo(g.groupId, g.name, count, 0));
            }

            // 순위 매기기, 표가 같으면 같은 순위 (1, 1, 3 ...)
            for (int i = 0; i < ranking.size(); i++) {
                RankInfo r = ranking.get(i);
                if (i > 0 && ranking.get(i - 1).count == r.count) {
                    r.rank = ranking.get(i - 1).rank;
                } else {
                    r.rank = i + 1;
                }
            }

            Vector<String> voters = new Vector<String>();
            for (int i = 0; i < votes.size(); i++) {
                voters.add(votes.get(i).voterName);
            }
            return new VoteResult(ranking, voters);
        }

        // 새 카드를 미분류 칸 맨 끝에 추가
        public synchronized IdeaCard addCard(String text, String author) {
            cardCount++;

            IdeaCard card = new IdeaCard(text);
            card.cardId = "C" + cardCount;
            card.authorName = author;
            card.groupId = null;
            card.order = countCards(null);
            cards.add(card);

            return card;
        }

        // 새 칸을 맨 오른쪽에 추가
        public synchronized Group addGroup(String name, String creator) {
            groupCount++;

            Group group = new Group(name);
            group.groupId = "G" + groupCount;
            group.order = groups.size();
            group.createdBy = creator;
            groups.add(group);

            return group;
        }

        public IdeaCard findCard(String cardId) {
            for (int i = 0; i < cards.size(); i++) {
                if (cards.get(i).cardId.equals(cardId)) {
                    return cards.get(i);
                }
            }
            return null;
        }

        // null은 미분류 칸이므로 항상 있음
        public boolean groupExists(String groupId) {
            return groupId == null || groupName(groupId) != null;
        }

        public String groupName(String groupId) {
            if (groupId == null) {
                return "미분류";
            }
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).groupId.equals(groupId)) {
                    return groups.get(i).name;
                }
            }
            return null;
        }

        // 비어 있거나 내가 이미 잡은 카드면 성공
        public synchronized boolean lock(IdeaCard card, String name) {
            if (card.lockedBy == null || card.lockedBy.equals(name)) {
                card.lockedBy = name;
                lockTimes.put(card.cardId, System.currentTimeMillis());
                return true;
            }
            return false;
        }

        // 내가 잡은 카드만 풀 수 있음
        public synchronized boolean unlock(IdeaCard card, String name) {
            if (name.equals(card.lockedBy)) {
                card.lockedBy = null;
                return true;
            }
            return false;
        }

        // 이 사람이 잡고 있던 카드를 모두 풀고, 풀린 카드 목록 돌려주기
        public synchronized Vector<IdeaCard> unlockAll(String name) {
            Vector<IdeaCard> unlocked = new Vector<IdeaCard>();

            for (int i = 0; i < cards.size(); i++) {
                IdeaCard card = cards.get(i);
                if (name.equals(card.lockedBy)) {
                    card.lockedBy = null;
                    unlocked.add(card);
                }
            }
            return unlocked;
        }

        // 잡은 지 5초가 지난 카드의 잠금을 풀고, 풀린 카드 목록 돌려주기
        public synchronized Vector<IdeaCard> unlockExpired() {
            Vector<IdeaCard> unlocked = new Vector<IdeaCard>();
            long now = System.currentTimeMillis();

            for (int i = 0; i < cards.size(); i++) {
                IdeaCard card = cards.get(i);
                if (card.lockedBy != null && now - lockTimes.get(card.cardId) > 5000) {
                    card.lockedBy = null;
                    unlocked.add(card);
                }
            }
            return unlocked;
        }

        // 모든 카드의 잠금을 풀고, 풀린 카드 목록 돌려주기 (투표 단계로 넘어갈 때)
        public synchronized Vector<IdeaCard> unlockEveryone() {
            Vector<IdeaCard> unlocked = new Vector<IdeaCard>();

            for (int i = 0; i < cards.size(); i++) {
                IdeaCard card = cards.get(i);
                if (card.lockedBy != null) {
                    card.lockedBy = null;
                    unlocked.add(card);
                }
            }
            return unlocked;
        }

        // 카드를 다른 칸의 toIndex번째로 옮기고 잠금 해제, 잠근 사람이 아니면 false
        public synchronized boolean move(IdeaCard card, CardMove move, String name) {
            if (!name.equals(card.lockedBy)) {
                return false;
            }

            move.fromGroupId = card.groupId; // 실제로 있던 칸
            cards.removeElement(card);

            // 옮길 칸에서 toIndex번째 카드 앞에 끼워 넣기 (없으면 맨 끝)
            int position = cards.size();
            int index = 0;
            for (int i = 0; i < cards.size(); i++) {
                if (sameGroup(cards.get(i).groupId, move.toGroupId)) {
                    if (index == move.toIndex) {
                        position = i;
                        break;
                    }
                    index++;
                }
            }
            if (position == cards.size()) {
                move.toIndex = countCards(move.toGroupId); // 범위를 넘으면 맨 끝
            }

            cards.add(position, card);
            card.groupId = move.toGroupId;
            card.lockedBy = null;
            renumber();

            return true;
        }

        // 이 칸에 있는 카드 수
        private int countCards(String groupId) {
            int count = 0;
            for (int i = 0; i < cards.size(); i++) {
                if (sameGroup(cards.get(i).groupId, groupId)) {
                    count++;
                }
            }
            return count;
        }

        // 칸마다 order를 0, 1, 2 ... 로 다시 매기기
        private void renumber() {
            for (int i = 0; i < cards.size(); i++) {
                IdeaCard card = cards.get(i);
                card.order = 0;
                for (int j = 0; j < i; j++) {
                    if (sameGroup(cards.get(j).groupId, card.groupId)) {
                        card.order++;
                    }
                }
            }
        }

        // groupId 비교 (null = 미분류끼리도 같은 칸)
        private boolean sameGroup(String a, String b) {
            if (a == null) {
                return b == null;
            }
            return a.equals(b);
        }
    }

    // 진행 단계와 남은 시간 보관 (BoardManager처럼 내부 클래스)
    // 방장의 ClientHandler 스레드와 타이머 스레드가 같이 바꾸므로 synchronized
    private class PhaseManager {
        private String[] phases = { "WRITE", "GROUP", "VOTE", "RESULT" };
        private String[] names = { "쓰기", "묶기", "투표", "결과" };
        private int[] seconds = { 300, 300, 180, -1 }; // 단계별 제한 시간, -1은 타이머 없음

        private int index = 0; // 지금 단계 번호
        private boolean paused = true; // 처음에는 멈춤, 방장이 시작
        private int remainSec = seconds[0];

        // 서버를 다시 시작할 때 처음 상태로
        public synchronized void reset() {
            index = 0;
            paused = true;
            remainSec = seconds[0];
        }

        public synchronized PhaseChange makeMessage() {
            PhaseChange msg = new PhaseChange(phases[index], paused);
            msg.remainSec = remainSec;
            return msg;
        }

        public synchronized String getName() {
            return names[index];
        }

        public synchronized boolean canAddCard() {
            return index == 0; // 쓰기
        }

        public synchronized boolean canMoveCard() {
            return index <= 1; // 쓰기, 묶기
        }

        public synchronized boolean isVoting() {
            return index == 2;
        }

        public synchronized boolean isResult() {
            return index == 3;
        }

        // 방장이 바라는 단계와 멈춤 여부로 바꾸기
        // 바뀐 내용을 글로 돌려줌, 없는 단계면 null, 바뀐 것이 없으면 ""
        public synchronized String change(String toPhase, boolean wantPaused) {
            int to = -1;
            for (int i = 0; i < phases.length; i++) {
                if (phases[i].equals(toPhase)) {
                    to = i;
                }
            }
            if (to < 0) {
                return null;
            }

            String result = "";
            if (to != index) {
                index = to;
                remainSec = seconds[index];
                result = "'" + names[index] + "' 단계로 넘겼습니다. ";
            }

            if (seconds[index] < 0) {
                paused = true; // 결과 단계는 타이머 없음
            } else if (wantPaused && !paused) {
                paused = true;
                result += "타이머를 멈췄습니다.";
            } else if (!wantPaused && paused) {
                paused = false;
                result += "타이머를 시작했습니다.";
            }
            return result.trim();
        }

        // 진행 여부에서 "잠시 멈춤": 타이머가 돌고 있었으면 멈추고 true
        public synchronized boolean pause() {
            if (paused || remainSec < 0) {
                return false;
            }
            paused = true;
            return true;
        }

        // 1초 지남: 시간이 다 되어 다음 단계로 넘어가면 true
        public synchronized boolean tick() {
            if (paused || remainSec < 0) {
                return false;
            }

            remainSec--;
            if (remainSec > 0) {
                return false;
            }

            // 결과 단계는 타이머가 없으므로 여기까지 오면 다음 단계가 항상 있음
            index++;
            remainSec = seconds[index];
            if (remainSec < 0) {
                paused = true;
            }
            return true;
        }
    }

    public static void main(String[] args) {
        int port = 54321;

        new BrainBoardServer(port);
    }
}
