// 2271455 여문수
package server;

import common.msg.*;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.*;
import java.net.*;
import java.util.Vector;

public class BrainBoardServer {
    private JFrame frame;
    private JButton connect;
    private JButton disconnect;
    private JButton exit;
    private JTextArea display;
    private int port;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private Vector<ClientHandler> users = new Vector<ClientHandler>();
    private BoardManager board = new BoardManager();
    private PhaseManager phase = new PhaseManager(); // 진행 단계와 단계 타이머
    private int userCount = 0; // userId 발급용 번호

    public BrainBoardServer(int port) {
        frame = new JFrame("BrainBoard Server");
        this.port = port;

        buildGUI();

        frame.setBounds(200, 100, 700, 500);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setVisible(true);
    }

    private void buildGUI() {
        frame.add(createDisplayPanel(), BorderLayout.CENTER);
        frame.add(createControlPanel(), BorderLayout.SOUTH);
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
        phase.stopTimer(); // 서버를 멈추면 단계 타이머도 멈춤

        try {
            acceptThread = null;
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException e) {
            printDisplay("서버 소켓 닫기 오류> " + e.getMessage());
        }

        // 접속 중인 클라이언트 연결도 모두 닫기
        // 닫는 동안 users에서 빠져나가므로 복사본으로 반복
        Vector<ClientHandler> list = new Vector<ClientHandler>(users);
        for (int i = 0; i < list.size(); i++) {
            list.get(i).closeSocket();
        }
    }

    private void printDisplay(String msg) {
        display.append(msg + "\n");
        display.setCaretPosition(display.getDocument().getLength());
    }

    // 입장한 모든 사람에게 보내기 (ClientHandler 밖, 타이머 스레드에서 사용)
    private void broadcastAll(Message msg) {
        for (int i = 0; i < users.size(); i++) {
            ClientHandler c = users.get(i);
            if (c.userName != null) {
                c.send(msg);
            }
        }
    }

    // 입장을 마친 사람들의 목록 만들기
    private UserListUpdate makeUserList() {
        Vector<UserInfo> list = new Vector<UserInfo>();

        for (int i = 0; i < users.size(); i++) {
            ClientHandler c = users.get(i);
            if (c.userName != null) {
                list.add(new UserInfo(c.userName, c.host, "ONLINE"));
            }
        }
        return new UserListUpdate(list);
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

        public ClientHandler(Socket clientSocket) {
            this.clientSocket = clientSocket;
        }

        private void receiveMessages(Socket cs) {
            try {
                // 출력 스트림을 먼저 만들고 flush (양쪽이 입력 스트림부터 만들면 서로 기다리며 멈춤)
                out = new ObjectOutputStream(new BufferedOutputStream(cs.getOutputStream()));
                out.flush();
                in = new ObjectInputStream(new BufferedInputStream(cs.getInputStream()));

                while (true) {
                    Message msg = (Message) in.readObject();
                    printDisplay("수신 < " + who() + ": " + msg);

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
                    } else {
                        sendMessage(new ErrorMessage("BAD_REQUEST", "아직 처리하지 않는 요청입니다."));
                    }
                }
            } catch (IOException e) {
                printDisplay(who() + " 연결 종료");
            } catch (ClassNotFoundException e) {
                printDisplay("객체 읽기 오류> " + e.getMessage());
            } finally {
                removeUser();
                closeSocket();
            }
        }

        // [2] 입장 요청 처리, 성공하면 true
        private boolean handleJoin(JoinRequest req) {
            String name = req.userName;
            if (name != null) {
                name = name.trim();
            }

            if (name == null || name.length() == 0 || name.length() > 20) {
                sendMessage(new JoinResult(false, null, null, false, "이름은 1~20자로 입력하세요."));
                return false;
            }
            if (isNameUsed(name)) {
                sendMessage(new JoinResult(false, null, null, false, "이미 사용 중인 이름입니다."));
                return false;
            }

            userCount++;
            userId = "U" + userCount;
            host = (joinedCount() == 0); // 첫 입장자가 방장
            userName = name;

            // [3] 본인에게 입장 성공 (sessionToken은 재접속 기능에서 사용 예정)
            sendMessage(new JoinResult(true, userId, null, host, null));

            // 늦게 들어온 사람에게 지금까지의 칸과 카드 보내기
            for (int i = 0; i < board.groups.size(); i++) {
                sendMessage(board.groups.get(i));
            }
            for (int i = 0; i < board.cards.size(); i++) {
                sendMessage(board.cards.get(i));
            }
            sendMessage(phase.makeMessage()); // 지금 단계와 남은 시간

            // [5][7] 전체에 입장 안내와 접속자 목록
            broadcasting(new ChatMessage("SERVER", userName + "님이 입장했습니다."));
            broadcasting(makeUserList());
            printDisplay("새 참가자: " + userName + " / 현재 참가자 수: " + joinedCount());
            return true;
        }

        // [9] 채팅: 보낸 사람 이름을 붙여 전체에 전달
        private void handleChat(ChatMessage msg) {
            if (msg.text == null || msg.text.trim().length() == 0) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "빈 메시지는 보낼 수 없습니다."));
                return;
            }
            msg.senderName = userName;
            broadcasting(msg);
        }

        // [10][11] 카드 등록: 번호를 붙여 미분류 칸에 넣고 전체에 전달
        private void handleCard(IdeaCard req) {
            if (!phase.canAddCard()) {
                sendWrongPhase(req, "카드는 쓰기 단계에서만 등록할 수 있습니다.");
                return;
            }
            if (req.text == null || req.text.trim().length() == 0) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "카드 내용을 입력하세요."));
                return;
            }

            IdeaCard card = board.addCard(req.text.trim(), userName);
            broadcasting(card);
            broadcasting(new ActivityLog(userName + "님이 '" + card.text + "' 카드를 추가함"));
        }

        // [12] 칸 만들기: 번호를 붙여 전체에 전달
        private void handleGroup(Group req) {
            if (!phase.canEditBoard()) {
                sendWrongPhase(req, "칸은 쓰기·묶기 단계에서만 만들 수 있습니다.");
                return;
            }
            if (req.name == null || req.name.trim().length() == 0) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "칸 이름을 입력하세요."));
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

            // 잠금 해제는 단계와 상관없이 허용
            if (!"UNLOCK".equals(req.action) && !phase.canEditBoard()) {
                sendWrongPhase(req, "카드는 쓰기·묶기 단계에서만 옮길 수 있습니다.");
                return;
            }

            if ("UNLOCK".equals(req.action)) {
                if (board.unlock(card, userName)) {
                    broadcasting(card); // 잠금 풀린 카드
                }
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
            if (!phase.canEditBoard()) {
                sendWrongPhase(req, "카드는 쓰기·묶기 단계에서만 옮길 수 있습니다.");
                return;
            }
            IdeaCard card = board.findCard(req.cardId);
            if (card == null || !board.groupExists(req.toGroupId)) {
                sendMessage(new ErrorMessage("BAD_REQUEST", "없는 카드나 칸입니다."));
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

        // [17] 단계 바꾸기·멈춤·재개 (방장만)
        private void handlePhase(PhaseChange req) {
            if (!host) {
                ErrorMessage err = new ErrorMessage("NOT_HOST", "방장만 단계를 바꿀 수 있습니다.");
                err.requestId = req.requestId;
                sendMessage(err);
                return;
            }

            String result = phase.change(req.phase, req.paused);
            if (result == null) {
                ErrorMessage err = new ErrorMessage("BAD_REQUEST", "없는 단계입니다.");
                err.requestId = req.requestId;
                sendMessage(err);
                return;
            }
            if (result.length() == 0) {
                return; // 바뀐 것이 없음
            }

            printDisplay("단계 변경 > " + userName + ": " + result);
            broadcasting(new ActivityLog(userName + "님이 " + result));
            phase.afterChange();
        }

        // [23] 지금 단계에서 할 수 없는 요청
        private void sendWrongPhase(Message req, String text) {
            ErrorMessage err = new ErrorMessage("WRONG_PHASE", text);
            err.requestId = req.requestId;
            sendMessage(err);
        }

        // [6][7] 퇴장 처리
        private void removeUser() {
            users.removeElement(this);

            if (userName == null) {
                return; // 입장 전에 나간 경우는 안내 없음
            }

            // [16] 나간 사람이 잡고 있던 카드는 잠금 해제
            Vector<IdeaCard> unlocked = board.unlockAll(userName);
            for (int i = 0; i < unlocked.size(); i++) {
                broadcasting(unlocked.get(i));
            }

            // 방장이 나가면 남은 사람 중 첫 번째가 방장
            if (host) {
                for (int i = 0; i < users.size(); i++) {
                    ClientHandler c = users.get(i);
                    if (c.userName != null) {
                        c.host = true;
                        broadcasting(new ActivityLog(c.userName + "님이 방장이 되었습니다."));
                        break;
                    }
                }
            }

            broadcasting(new ChatMessage("SERVER", userName + "님이 나갔습니다."));
            broadcasting(makeUserList());
            printDisplay(userName + " 퇴장. 현재 참가자 수: " + joinedCount());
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
            printDisplay("방송 > " + msg);
            for (int i = 0; i < users.size(); i++) {
                ClientHandler c = users.get(i);
                if (c.userName != null) {
                    c.send(msg);
                }
            }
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

        // 모든 잠금을 풀고, 풀린 카드 목록 돌려주기 (투표 단계로 넘어갈 때)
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

    // 진행 단계와 단계 타이머 (BoardManager처럼 내부 클래스)
    // 쓰기 -> 묶기 -> 투표 -> 결과, 시간이 다 되면 다음 단계로 자동으로 넘어감
    // 여러 ClientHandler 스레드와 타이머 스레드가 같이 쓰므로 바꾸는 메서드는 synchronized
    private class PhaseManager {
        private final String[] PHASES = { "WRITE", "GROUP", "VOTE", "RESULT" };
        private final String[] NAMES = { "쓰기", "묶기", "투표", "결과" };
        private final int[] SECONDS = { 300, 300, 180, -1 }; // 단계별 제한 시간(초), -1은 타이머 없음

        private int index = 0; // 지금 단계 번호
        private boolean paused = true; // 처음에는 멈춘 상태, 방장이 시작
        private long remainMs = SECONDS[0] * 1000L; // 멈춰 있을 때 남은 시간
        private long endsAt = 0; // 돌고 있을 때 끝나는 시각
        private Thread timerThread;

        // 지금 상태를 메시지로 만들기
        public synchronized PhaseChange makeMessage() {
            PhaseChange msg = new PhaseChange(PHASES[index], paused);

            if (SECONDS[index] < 0) {
                msg.remainSec = -1;
                msg.endsAt = 0;
            } else if (paused) {
                msg.remainSec = (int) ((remainMs + 999) / 1000);
                msg.endsAt = 0;
            } else {
                long left = endsAt - System.currentTimeMillis();
                if (left < 0) {
                    left = 0;
                }
                msg.remainSec = (int) ((left + 999) / 1000);
                msg.endsAt = endsAt;
            }
            return msg;
        }

        public synchronized boolean canAddCard() {
            return index == 0; // 쓰기
        }

        public synchronized boolean canEditBoard() {
            return index <= 1; // 쓰기, 묶기
        }

        // 방장이 보낸 바라는 상태로 바꾸기
        // 바뀐 내용을 글로 돌려줌, 없는 단계면 null, 바뀐 것이 없으면 ""
        public synchronized String change(String toPhase, boolean wantPaused) {
            int to = findPhase(toPhase);
            if (to < 0) {
                return null;
            }

            String result = "";
            if (to != index) {
                moveTo(to);
                result = "'" + NAMES[index] + "' 단계로 넘겼습니다.";
            }

            if (wantPaused && !paused) {
                pause();
                result += (result.length() > 0 ? " " : "") + "타이머를 멈췄습니다.";
            } else if (!wantPaused && paused && SECONDS[index] >= 0) {
                resume();
                result += (result.length() > 0 ? " " : "") + "타이머를 시작했습니다.";
            }
            return result;
        }

        // 단계가 바뀐 뒤 전체에 알리기 (잠금 정리 + 지금 상태)
        public void afterChange() {
            if (!canEditBoard()) {
                // 투표·결과 단계에서는 카드를 못 옮기므로 잡혀 있던 카드는 모두 풀기
                Vector<IdeaCard> unlocked = board.unlockEveryone();
                for (int i = 0; i < unlocked.size(); i++) {
                    broadcastAll(unlocked.get(i));
                }
            }
            PhaseChange msg = makeMessage();
            printDisplay("방송 > " + msg);
            broadcastAll(msg);
        }

        private int findPhase(String name) {
            for (int i = 0; i < PHASES.length; i++) {
                if (PHASES[i].equals(name)) {
                    return i;
                }
            }
            return -1;
        }

        // to번째 단계로 이동, 타이머가 돌던 중이면 새 단계 시간으로 계속 돔
        private void moveTo(int to) {
            index = to;
            remainMs = SECONDS[index] * 1000L;

            if (SECONDS[index] < 0) {
                // 결과 단계는 타이머 없음
                paused = true;
                remainMs = 0;
                stopTimer();
            } else if (!paused) {
                endsAt = System.currentTimeMillis() + remainMs;
            }
        }

        private void pause() {
            remainMs = endsAt - System.currentTimeMillis();
            if (remainMs < 0) {
                remainMs = 0;
            }
            paused = true;
            stopTimer();
        }

        private void resume() {
            endsAt = System.currentTimeMillis() + remainMs;
            paused = false;
            startTimer();
        }

        private void startTimer() {
            timerThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (timerThread == Thread.currentThread()) {
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException e) {
                            return;
                        }
                        if (timerThread != Thread.currentThread()) {
                            return; // 자는 동안 멈춤·단계 이동으로 취소됨
                        }
                        tick();
                    }
                }
            });
            timerThread.start();
        }

        // null로 바꿔 두면 타이머 스레드가 다음 확인 때 스스로 끝남
        public synchronized void stopTimer() {
            timerThread = null;
        }

        // 1초마다: 시간이 다 됐으면 다음 단계로, 그리고 전체에 남은 시간 알리기
        private void tick() {
            String moved = null;

            synchronized (this) {
                if (paused) {
                    return;
                }
                if (System.currentTimeMillis() >= endsAt && index < PHASES.length - 1) {
                    moveTo(index + 1);
                    moved = NAMES[index];
                }
            }

            if (moved != null) {
                printDisplay("시간 종료 > '" + moved + "' 단계로 자동 이동");
                broadcastAll(new ActivityLog("시간이 다 되어 '" + moved + "' 단계로 넘어갑니다."));
                afterChange();
            } else {
                broadcastAll(makeMessage()); // 1초마다라 서버 로그에는 안 남김
            }
        }
    }

    public static void main(String[] args) {
        int port = 54321;

        new BrainBoardServer(port);
    }
}
