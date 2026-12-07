// 2271424 이상언
package client;

import common.msg.*;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.io.*;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.NoSuchElementException;
import java.util.Scanner;
import java.util.Vector;

public class BrainBoardClient {
    private JFrame frame;

    // 상단 바
    private JLabel phaseLabel;
    private JLabel timeLabel;
    private JButton startTimer; // 방장만: 타이머 시작·멈춤
    private JButton nextPhase; // 방장만: 다음 단계

    // [30] 방장에게만 보이는 진행 여부 질문 (자리 비움·끊김·퇴장 때)
    private JPanel proceedPanel;
    private JLabel proceedLabel;

    // 진행 단계 (서버가 보낸 PhaseChange로만 바뀜)
    private String[] phases = { "WRITE", "GROUP", "VOTE", "RESULT" };
    private String[] phaseNames = { "쓰기", "묶기", "투표", "결과" };
    private int phaseIndex = 0;
    private boolean paused = true;
    private int remainSec = -1; // -1이면 타이머 없음
    private Thread timerThread; // 1초마다: 남은 시간 표시, 하트비트, 응답 확인
    private boolean voted = false; // 이번 투표에서 이미 투표함 (서버가 보낸 voters로 판단)

    // 끊김 감지·재접속
    private JLabel connectionLabel;
    private String sessionToken; // 입장할 때 서버가 준 재접속용 토큰
    private boolean reconnecting = false;
    private Thread reconnectThread;
    private long lastHeard; // 서버에게서 마지막으로 무언가 받은 시각

    // 가운데 칸 보드
    private JPanel boardPanel; // 칸들을 가로로 붙이는 패널
    private Vector<GroupColumn> columns = new Vector<GroupColumn>(); // 0번은 항상 미분류
    private HashMap<String, CardView> cardViews = new HashMap<String, CardView>(); // cardId → 카드
    private CardView dragCard; // 지금 끌고 있는 카드

    // 오른쪽: 접속자, 최근 활동, 채팅
    private JList<String> userList; // 우클릭 메뉴를 띄우려고 줄 단위로 고를 수 있는 JList
    private Vector<String> userNames = new Vector<String>(); // userList 각 줄의 이름 (같은 순서)
    private JTextArea activity;
    private JTextArea display;
    private JTextField chatInput;
    private JButton send;

    // 아래쪽: 카드·칸 입력
    private JTextField cardInput;
    private JButton addCard;
    private JTextField groupInput;
    private JButton addGroup;

    // 아래쪽: 접속 정보와 버튼
    private JTextField userID;
    private JButton connect;
    private JButton disconnect;
    private JButton exit;

    private boolean connected = false; // 서버에 연결됨
    private boolean joined = false; // 입장까지 성공함
    private String myName;
    private boolean host = false;
    private String serverAddress;
    private int serverPort;
    private Socket socket;
    private ObjectOutputStream out;
    private ObjectInputStream in;
    private Thread receiveThread;

    public BrainBoardClient() {
        frame = new JFrame("BrainBoard");

        readServerInfo();
        buildGUI();

        frame.setBounds(150, 80, 1100, 700);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setVisible(true);
    }

    // server.txt에서 접속할 서버 주소와 포트 읽기 (1줄: 주소, 2줄: 포트)
    private void readServerInfo() {
        serverAddress = "localhost";
        serverPort = 54321;

        try {
            Scanner reader = new Scanner(new BufferedReader(new InputStreamReader(new FileInputStream("server.txt"), "UTF-8")));
            serverAddress = reader.next();
            serverPort = reader.nextInt();
            reader.close();
        } catch (IOException e) {
            System.out.println("server.txt를 읽을 수 없어 기본값을 사용합니다.");
        } catch (NoSuchElementException e) {
            System.out.println("server.txt 형식이 잘못되어 기본값을 사용합니다.");
        }
    }

    private void buildGUI() {
        frame.add(createTopPanel(), BorderLayout.NORTH);
        frame.add(createBoardPanel(), BorderLayout.CENTER);
        frame.add(createSidePanel(), BorderLayout.EAST);
        frame.add(createBottomPanel(), BorderLayout.SOUTH);

        updateButtonState();
    }

    // 상단 바: 프로그램 이름, 진행 단계, 남은 시간, 방장용 단계 버튼
    private JPanel createTopPanel() {
        JPanel topPanel = new JPanel();
        topPanel.setLayout(new BorderLayout());

        JLabel title = new JLabel("  브레인보드");
        title.setFont(new Font("Dialog", Font.BOLD, 18));

        JPanel statePanel = new JPanel();
        statePanel.setLayout(new FlowLayout(FlowLayout.RIGHT));
        phaseLabel = new JLabel("단계: 쓰기");
        timeLabel = new JLabel("남은 시간  --:--");
        startTimer = new JButton("시작");
        nextPhase = new JButton("다음 단계");

        // 바라는 상태만 서버에 보내고, 화면은 서버가 돌려준 PhaseChange로 바뀜
        startTimer.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendMessage(new PhaseChange(phases[phaseIndex], !paused));
            }
        });

        nextPhase.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendMessage(new PhaseChange(phases[phaseIndex + 1], paused));
            }
        });

        statePanel.add(createProceedPanel());
        statePanel.add(phaseLabel);
        statePanel.add(new JLabel("   "));
        statePanel.add(timeLabel);
        statePanel.add(new JLabel("   "));
        statePanel.add(startTimer);
        statePanel.add(nextPhase);

        topPanel.add(title, BorderLayout.WEST);
        topPanel.add(statePanel, BorderLayout.EAST);

        return topPanel;
    }

    // [30] 질문 라벨 + 계속/잠시 멈춤 버튼, 답하면 숨김
    private JPanel createProceedPanel() {
        proceedPanel = new JPanel();
        proceedPanel.setLayout(new FlowLayout(FlowLayout.LEFT));
        proceedPanel.setBackground(new Color(255, 230, 180));

        proceedLabel = new JLabel();
        JButton keepGoing = new JButton("계속");
        JButton pause = new JButton("잠시 멈춤");

        keepGoing.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendMessage(new ProceedAnswer(true));
                proceedPanel.setVisible(false);
            }
        });

        pause.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendMessage(new ProceedAnswer(false));
                proceedPanel.setVisible(false);
            }
        });

        proceedPanel.add(proceedLabel);
        proceedPanel.add(keepGoing);
        proceedPanel.add(pause);
        proceedPanel.setVisible(false);

        return proceedPanel;
    }

    // 가운데: 칸 보드, 칸이 많아지면 스크롤
    private JScrollPane createBoardPanel() {
        boardPanel = new JPanel();
        boardPanel.setLayout(new GridLayout(1, 0, 8, 0));

        // 칸들을 왼쪽에 붙이고 높이는 꽉 채우기
        JPanel wrapper = new JPanel();
        wrapper.setLayout(new BorderLayout());
        wrapper.add(boardPanel, BorderLayout.WEST);

        resetBoard();

        return new JScrollPane(wrapper);
    }

    // 보드를 비우고 미분류 칸만 남기기 (접속할 때마다 서버가 칸·카드를 다시 보내줌)
    private void resetBoard() {
        boardPanel.removeAll();
        columns.clear();
        cardViews.clear();
        dragCard = null;

        GroupColumn unsorted = new GroupColumn(null, "미분류");
        columns.add(unsorted);
        boardPanel.add(unsorted);

        boardPanel.revalidate();
        boardPanel.repaint();
    }

    // 오른쪽: 위에 접속자와 최근 활동, 아래에 채팅
    private JPanel createSidePanel() {
        JPanel sidePanel = new JPanel();
        sidePanel.setLayout(new GridLayout(3, 1));
        sidePanel.setPreferredSize(new Dimension(300, 0));

        userList = new JList<String>();
        userList.addMouseListener(new MouseListener() {
            // 운영체제마다 팝업을 띄우는 시점이 달라서 누를 때와 뗄 때 모두 확인
            @Override
            public void mousePressed(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    showUserMenu(e);
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) {
                    showUserMenu(e);
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
            }

            @Override
            public void mouseEntered(MouseEvent e) {
            }

            @Override
            public void mouseExited(MouseEvent e) {
            }
        });
        activity = new JTextArea();
        activity.setEditable(false);
        activity.setLineWrap(true);

        sidePanel.add(createTitledPanel("접속자", new JScrollPane(userList)));
        sidePanel.add(createTitledPanel("최근 활동", new JScrollPane(activity)));
        sidePanel.add(createChatPanel());

        return sidePanel;
    }

    // 제목 라벨 + 내용 하나로 된 패널
    private JPanel createTitledPanel(String title, JComponent content) {
        JPanel panel = new JPanel();
        panel.setLayout(new BorderLayout());

        panel.add(new JLabel(" " + title), BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);

        return panel;
    }

    private JPanel createChatPanel() {
        JPanel chatPanel = new JPanel();
        chatPanel.setLayout(new BorderLayout());

        display = new JTextArea();
        display.setEditable(false);
        display.setLineWrap(true);

        JPanel inputPanel = new JPanel();
        inputPanel.setLayout(new BorderLayout());
        chatInput = new JTextField();
        send = new JButton("보내기");
        inputPanel.add(chatInput, BorderLayout.CENTER);
        inputPanel.add(send, BorderLayout.EAST);

        chatInput.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendChat();
            }
        });

        send.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendChat();
            }
        });

        chatPanel.add(new JLabel(" 채팅"), BorderLayout.NORTH);
        chatPanel.add(new JScrollPane(display), BorderLayout.CENTER);
        chatPanel.add(inputPanel, BorderLayout.SOUTH);

        return chatPanel;
    }

    // 카드 등록, 칸 추가 입력
    private JPanel createInputPanel() {
        JPanel inputPanel = new JPanel();
        inputPanel.setLayout(new FlowLayout(FlowLayout.LEFT));

        cardInput = new JTextField(25);
        addCard = new JButton("카드 등록");
        groupInput = new JTextField(12);
        addGroup = new JButton("칸 추가");

        ActionListener cardListener = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendCard();
            }
        };
        cardInput.addActionListener(cardListener);
        addCard.addActionListener(cardListener);

        ActionListener groupListener = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendGroup();
            }
        };
        groupInput.addActionListener(groupListener);
        addGroup.addActionListener(groupListener);

        inputPanel.add(new JLabel("아이디어: "));
        inputPanel.add(cardInput);
        inputPanel.add(addCard);
        inputPanel.add(new JLabel("      새 칸 이름: "));
        inputPanel.add(groupInput);
        inputPanel.add(addGroup);

        return inputPanel;
    }

    // 아이디 입력과 접속할 서버 정보 (서버 정보는 server.txt에서 읽은 값)
    private JPanel createInfoPanel() {
        JPanel infoPanel = new JPanel();
        infoPanel.setLayout(new FlowLayout(FlowLayout.LEFT));

        userID = new JTextField(10);

        try {
            InetAddress local = InetAddress.getLocalHost();
            String addr = local.getHostAddress();
            String[] part = addr.split("\\.");
            userID.setText("guest" + part[3]);
        } catch (UnknownHostException e) {
            userID.setText("guest");
        }

        infoPanel.add(new JLabel("이름: "));
        infoPanel.add(userID);
        infoPanel.add(new JLabel("   서버: " + serverAddress + " : " + serverPort + " (server.txt)"));
        connectionLabel = new JLabel("   연결: 끊김");
        infoPanel.add(connectionLabel);

        return infoPanel;
    }

    private JPanel createControlPanel() {
        JPanel controlPanel = new JPanel();
        controlPanel.setLayout(new GridLayout(1, 3));

        connect = new JButton("접속하기");
        disconnect = new JButton("접속 끊기");
        exit = new JButton("종료");

        // 연결 후 입장 요청까지 보내기, 입장 결과는 receiveMessage()에서 처리
        connect.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                connected = connectToServer();
                if (connected) {
                    sendMessage(new JoinRequest(userID.getText(), null));
                }
                updateButtonState();
            }
        });

        disconnect.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                disconnect();
            }
        });

        exit.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (connected) {
                    disconnect();
                }
                System.exit(0);
            }
        });

        controlPanel.add(connect);
        controlPanel.add(disconnect);
        controlPanel.add(exit);

        return controlPanel;
    }

    private JPanel createBottomPanel() { // 입력 패널, 정보 패널, 컨트롤 패널 합치기
        JPanel bottomPanel = new JPanel();
        bottomPanel.setLayout(new BorderLayout());

        bottomPanel.add(createInputPanel(), BorderLayout.NORTH);
        bottomPanel.add(createInfoPanel(), BorderLayout.CENTER);
        bottomPanel.add(createControlPanel(), BorderLayout.SOUTH);

        return bottomPanel;
    }

    private void updateButtonState() { // 버튼의 상태 관리
        // 재접속 중에도 접속 끊기로 그만둘 수 있음
        connect.setEnabled(!connected && !reconnecting);
        disconnect.setEnabled(connected || reconnecting);
        exit.setEnabled(!connected && !reconnecting);
        userID.setEditable(!connected && !reconnecting);

        if (joined) {
            connectionLabel.setText("   연결: 연결됨");
        } else if (!reconnecting) {
            connectionLabel.setText("   연결: 끊김"); // 재접속 중 표시는 reconnectLoop()가 함
        }

        // 입장까지 성공해야 채팅·카드·칸 입력 가능
        chatInput.setEnabled(joined);
        send.setEnabled(joined);
        // 카드는 쓰기 단계, 칸은 쓰기·묶기 단계에서만 (서버도 WRONG_PHASE로 막음)
        cardInput.setEnabled(joined && phaseIndex == 0);
        addCard.setEnabled(joined && phaseIndex == 0);
        groupInput.setEnabled(joined && phaseIndex <= 1);
        addGroup.setEnabled(joined && phaseIndex <= 1);

        // 단계 버튼은 방장만, 결과 단계에서는 끝
        startTimer.setEnabled(joined && host && remainSec >= 0);
        nextPhase.setEnabled(joined && host && phaseIndex < phases.length - 1);

        // 투표 버튼은 투표 단계에만 보이고, 투표하면 꺼짐 (0번 미분류 칸은 투표 대상 아님)
        for (int i = 1; i < columns.size(); i++) {
            JButton vote = columns.get(i).voteButton;
            vote.setVisible(phaseIndex == 2);
            vote.setEnabled(joined && phaseIndex == 2 && !voted);
        }
    }

    private boolean connectToServer() {
        try {
            socket = new Socket(serverAddress, serverPort);

            // 출력 스트림을 먼저 만들고 flush (서버와 같은 순서)
            out = new ObjectOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            out.flush();
            in = new ObjectInputStream(new BufferedInputStream(socket.getInputStream()));

            receiveThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (receiveThread == Thread.currentThread()) {
                        receiveMessage();
                    }
                }
            });
            receiveThread.start();

            lastHeard = System.currentTimeMillis();
            timerThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    runTimer();
                }
            });
            timerThread.start();

            return true;
        } catch (IOException e) {
            if (!reconnecting) { // 재접속 중에는 실패할 때마다 찍지 않음
                printDisplay("클라이언트 접속 오류> " + e.getMessage());
            }
            return false;
        }
    }

    // 스레드를 멈추고 소켓만 닫기 (화면은 그대로)
    private void closeSocket() {
        receiveThread = null;
        timerThread = null;
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException e) {
            printDisplay("클라이언트 종료 오류> " + e.getMessage());
        }
    }

    // 접속 끊기 버튼, 재접속 실패: 모두 처음 상태로
    private void disconnect() {
        reconnectThread = null;
        reconnecting = false;
        sessionToken = null;
        closeSocket();

        connected = false;
        joined = false;
        host = false;
        voted = false;
        frame.setTitle("BrainBoard");
        userNames.clear();
        userList.setListData(new Vector<String>());
        proceedPanel.setVisible(false);
        showPhase(new PhaseChange(phases[0], true)); // 단계 표시도 처음으로
        resetBoard();
        updateButtonState();
    }

    // 화면 스레드와 하트비트를 보내는 타이머 스레드가 같은 out에 쓰므로 synchronized
    // 보내기에 실패하면 소켓을 닫아 받는 스레드가 끊김으로 처리하게 함
    private synchronized void sendMessage(Message msg) {
        if (!connected) {
            return;
        }
        try {
            out.writeObject(msg);
            out.flush();
            out.reset();
        } catch (IOException e) {
            printDisplay("메시지 보내기 오류> " + e.getMessage());
            try {
                socket.close();
            } catch (IOException ex) {
                printDisplay("클라이언트 종료 오류> " + ex.getMessage());
            }
        }
    }

    // [21] 서버가 끊김: 화면은 그대로 두고 2초마다 다시 접속 (최대 30번 = 60초)
    private void connectionLost() {
        if (!joined) {
            printDisplay("서버 연결이 끊어졌습니다.");
            disconnect();
            return;
        }

        printDisplay("서버 연결이 끊어졌습니다. 다시 연결합니다...");
        closeSocket();
        connected = false;
        joined = false;
        reconnecting = true;
        updateButtonState();
        startReconnect();
    }

    private void startReconnect() {
        reconnectThread = new Thread(new Runnable() {
            @Override
            public void run() {
                reconnectLoop();
            }
        });
        reconnectThread.start();
    }

    private void reconnectLoop() {
        for (int i = 1; i <= 30; i++) {
            if (reconnectThread != Thread.currentThread()) {
                return; // 접속 끊기를 누름
            }
            connectionLabel.setText("   연결: 재접속 중 (" + i + "/30)");

            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                return;
            }
            if (reconnectThread != Thread.currentThread()) {
                return;
            }

            if (connectToServer()) {
                connected = true;
                // [22] 토큰이 있으면 같은 사람으로 복구, 없으면 같은 이름으로 새로 입장
                sendMessage(new JoinRequest(myName, sessionToken));
                updateButtonState();
                return;
            }
        }

        printDisplay("서버에 다시 연결하지 못했습니다.");
        disconnect();
    }

    // 채팅 보내기, 화면에는 서버가 돌려준 내용만 출력
    // [34] "/w 이름 내용"으로 쓰면 귓속말
    private void sendChat() {
        String text = chatInput.getText();
        if (text.trim().isEmpty()) {
            return;
        }

        if (text.startsWith("/w ")) {
            String[] parts = text.split(" ", 3); // "/w", 이름, 내용
            if (parts.length < 3 || parts[2].trim().isEmpty()) {
                printDisplay("[알림] 귓속말은 /w 이름 내용 으로 입력하세요.");
                return;
            }
            sendMessage(new Whisper(parts[1], null, parts[2]));
        } else {
            sendMessage(new ChatMessage(null, text));
        }
        chatInput.setText("");
    }

    // [28][31][32][34] 접속자 목록 우클릭 메뉴: 내 줄이면 상태, 다른 사람이면 방장 권한·강퇴·귓속말
    private void showUserMenu(MouseEvent e) {
        if (!joined) {
            return;
        }
        int index = userList.locationToIndex(e.getPoint());
        if (index < 0 || index >= userNames.size()) {
            return;
        }
        userList.setSelectedIndex(index);
        final String name = userNames.get(index);

        JPopupMenu menu = new JPopupMenu();

        if (name.equals(myName)) {
            menu.add(createStatusItem("온라인", "ONLINE"));
            menu.add(createStatusItem("자리 비움", "AWAY"));
            menu.add(createStatusItem("방해 금지", "BUSY"));
        } else {
            JMenuItem title = new JMenuItem(name + " -메뉴-");
            title.setEnabled(false);
            menu.add(title);

            if (host) {
                JMenuItem giveHost = new JMenuItem("방장 권한 주기");
                giveHost.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        sendMessage(new HostTransfer(name));
                    }
                });
                menu.add(giveHost);

                JMenuItem kick = new JMenuItem("강퇴하기");
                kick.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        sendMessage(new KickRequest(name, null));
                    }
                });
                menu.add(kick);
            }

            JMenuItem whisper = new JMenuItem("귓속말");
            whisper.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    chatInput.setText("/w " + name + " ");
                    chatInput.requestFocus();
                }
            });
            menu.add(whisper);
        }

        menu.show(userList, e.getX(), e.getY());
    }

    // 상태 메뉴 항목 하나 (화면 글자, 서버로 보낼 값)
    private JMenuItem createStatusItem(String text, final String status) {
        JMenuItem item = new JMenuItem(text);
        item.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendMessage(new StatusChange(status));
            }
        });
        return item;
    }

    // 카드 등록 요청 (cardId는 서버가 발급)
    private void sendCard() {
        String text = cardInput.getText();
        if (text.trim().isEmpty()) {
            return;
        }
        sendMessage(new IdeaCard(text));
        cardInput.setText("");
    }

    // 칸 추가 요청 (groupId는 서버가 발급)
    private void sendGroup() {
        String name = groupInput.getText();
        if (name.trim().isEmpty()) {
            return;
        }
        sendMessage(new Group(name));
        groupInput.setText("");
    }

    // 메시지 하나를 받아 종류별로 처리
    private void receiveMessage() {
        try {
            Message msg = (Message) in.readObject();
            lastHeard = System.currentTimeMillis();

            if (msg instanceof Heartbeat) {
                return; // 서버가 살아 있다는 것만 확인
            } else if (msg instanceof JoinResult) {
                handleJoinResult((JoinResult) msg);
            } else if (msg instanceof ChatMessage) {
                ChatMessage chat = (ChatMessage) msg;
                if ("SERVER".equals(chat.senderName)) {
                    printDisplay("*** " + chat.text + " ***");
                } else {
                    printDisplay(chat.senderName + ": " + chat.text);
                }
            } else if (msg instanceof UserListUpdate) {
                showUserList((UserListUpdate) msg);
            } else if (msg instanceof ActivityLog) {
                printActivity(((ActivityLog) msg).text);
            } else if (msg instanceof ErrorMessage) {
                printDisplay("[알림] " + ((ErrorMessage) msg).text);
            } else if (msg instanceof Group) {
                showGroup((Group) msg);
            } else if (msg instanceof IdeaCard) {
                showCard((IdeaCard) msg);
            } else if (msg instanceof CardMove) {
                moveCard((CardMove) msg);
            } else if (msg instanceof LockResult) {
                handleLockResult((LockResult) msg);
            } else if (msg instanceof PhaseChange) {
                showPhase((PhaseChange) msg);
            } else if (msg instanceof VoteResult) {
                showVoteResult((VoteResult) msg);
            } else if (msg instanceof Whisper) {
                showWhisper((Whisper) msg);
            } else if (msg instanceof ProceedAsk) {
                proceedLabel.setText(((ProceedAsk) msg).text);
                proceedPanel.setVisible(true);
            } else if (msg instanceof Kicked) {
                // [33] 강퇴: 재접속하지 않고 처음 상태로
                printDisplay("*** 강퇴되었습니다: " + ((Kicked) msg).reason + " ***");
                disconnect();
            }
        } catch (IOException e) {
            // 접속 끊기를 눌렀거나 재접속으로 새 스레드가 생겼으면 이 스레드는 그냥 끝남
            if (receiveThread == Thread.currentThread()) {
                connectionLost();
            }
        } catch (ClassNotFoundException e) {
            printDisplay("객체 읽기 오류> " + e.getMessage());
        }
    }

    // [3][4] 입장 결과
    private void handleJoinResult(JoinResult result) {
        if (result.ok) {
            if (reconnecting) {
                printDisplay("*** 서버에 다시 연결되었습니다 ***");
                resetBoard(); // 이어서 서버가 지금 보드를 다시 보내줌
            } else {
                printDisplay("입장했습니다.");
            }
            reconnecting = false;
            joined = true;
            myName = userID.getText().trim();
            host = result.host;
            sessionToken = result.sessionToken;
            updateTitle();
            updateButtonState();
        } else if (reconnecting && sessionToken != null) {
            // 토큰이 만료됨 (60초가 지났거나 서버가 다시 시작됨) → 같은 이름으로 새로 입장
            printDisplay("[알림] " + result.reason + " 새로 입장합니다.");
            sessionToken = null;
            closeSocket();
            connected = false;
            startReconnect();
        } else {
            // 서버가 연결을 끊으므로 이쪽도 정리하고, 이름을 바꿔 다시 접속하게 함
            printDisplay("입장 실패: " + result.reason);
            disconnect();
        }
    }

    // [7] 접속자 목록 표시
    private void showUserList(UserListUpdate update) {
        Vector<String> lines = new Vector<String>();
        userNames.clear();

        for (int i = 0; i < update.users.size(); i++) {
            UserInfo u = update.users.get(i);
            String line = u.name;
            if (u.host) {
                line += " (방장)";
            }
            if ("AWAY".equals(u.status)) {
                line += " (자리 비움)";
            } else if ("BUSY".equals(u.status)) {
                line += " (방해 금지)";
            } else if ("DISCONNECTED".equals(u.status)) {
                line += " (오프라인)";
            }
            if (u.name.equals(myName)) {
                line += " - 나";
                host = u.host; // 방장이 바뀌었을 수 있음
            }
            lines.add(line);
            userNames.add(u.name);
        }
        userList.setListData(lines);
        if (!host) {
            proceedPanel.setVisible(false); // 방장을 넘겼으면 질문도 치움
        }
        updateTitle();
        updateButtonState(); // 방장이 바뀌면 단계 버튼도 바뀜
    }

    // [34] 귓속말: 내가 보낸 것과 받은 것을 다르게 표시
    private void showWhisper(Whisper msg) {
        if (msg.senderName.equals(myName)) {
            printDisplay("[귓속말] → " + msg.targetName + ": " + msg.text);
        } else {
            printDisplay("[귓속말] " + msg.senderName + " → 나: " + msg.text);
        }
    }

    // [17] 서버가 보낸 단계와 남은 시간 표시
    private void showPhase(PhaseChange msg) {
        int index = 0;
        for (int i = 0; i < phases.length; i++) {
            if (phases[i].equals(msg.phase)) {
                index = i;
            }
        }

        if (joined && index != phaseIndex) {
            printDisplay("*** '" + phaseNames[index] + "' 단계입니다 ***");
        }
        phaseIndex = index;
        paused = msg.paused;
        remainSec = msg.remainSec;

        String label = "단계: " + phaseNames[phaseIndex];
        if (paused && remainSec >= 0) {
            label += " (멈춤)";
        }
        phaseLabel.setText(label);

        if (paused) {
            startTimer.setText("시작");
        } else {
            startTimer.setText("멈춤");
        }
        showTime();
        updateButtonState();
    }

    // 남은 시간을 분:초로 표시
    private void showTime() {
        if (remainSec < 0) {
            timeLabel.setText("남은 시간  --:--");
            return;
        }

        int min = remainSec / 60;
        int sec = remainSec % 60;
        String text = min + ":";
        if (sec < 10) {
            text += "0";
        }
        timeLabel.setText("남은 시간  " + text + sec);
    }

    // 1초마다: 남은 시간 1 줄이기 (단계가 넘어가는 건 서버가 정해서 알려줌)
    // 2초마다: [21] 하트비트 보내기, 5초 동안 서버에게서 아무것도 안 오면 끊김
    private void runTimer() {
        int count = 0;

        while (timerThread == Thread.currentThread()) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
            if (timerThread != Thread.currentThread()) {
                return;
            }
            count++;

            if (!paused && remainSec > 0) {
                remainSec--;
                showTime();
            }

            if (count % 2 == 0) {
                sendMessage(new Heartbeat());
            }

            if (System.currentTimeMillis() - lastHeard > 5000) {
                printDisplay("[알림] 서버 응답이 5초 동안 없습니다.");
                try {
                    socket.close(); // 받는 스레드가 끊김으로 처리 → connectionLost()
                } catch (IOException e) {
                    printDisplay("클라이언트 종료 오류> " + e.getMessage());
                }
                return;
            }
        }
    }

    // [12] 새 칸을 맨 오른쪽에 추가
    private void showGroup(Group group) {
        if (findColumn(group.groupId) != null) {
            return; // 이미 있는 칸
        }

        final GroupColumn column = new GroupColumn(group.groupId, group.name);

        // [18] 투표 버튼: 화면은 서버가 돌려준 VoteResult로 바뀜
        column.voteButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                sendMessage(new Vote(column.groupId));
            }
        });

        columns.add(column);
        boardPanel.add(column);
        boardPanel.revalidate();
        boardPanel.repaint();
        updateButtonState();
    }

    // [19] 칸마다 받은 표와 순위 표시, 결과 단계면 1위 칸을 선정 주제로 표시
    private void showVoteResult(VoteResult result) {
        voted = result.voters.contains(myName);

        for (int i = 0; i < result.ranking.size(); i++) {
            RankInfo r = result.ranking.get(i);
            GroupColumn column = findColumn(r.groupId);
            if (column != null) {
                boolean winner = phaseIndex == 3 && r.rank == 1 && r.count > 0;
                column.showVotes(r.count, r.rank, winner);
            }
        }
        updateButtonState();
    }

    // [11] 서버가 보낸 카드: 처음 보는 카드면 칸 맨 끝에 추가, 있던 카드면 모양만 갱신
    private void showCard(IdeaCard card) {
        CardView view = cardViews.get(card.cardId);

        if (view == null) {
            view = createCardView(card);
            cardViews.put(card.cardId, view);

            GroupColumn column = findColumn(card.groupId);
            if (column == null) {
                column = columns.get(0); // 모르는 칸이면 미분류에
            }
            column.addCard(view, -1);
        } else {
            boolean wasMine = myName != null && myName.equals(view.card.lockedBy);
            view.update(card, myName);

            // [16] 끌던 카드의 잠금이 5초가 지나 풀림 → 끌기 취소 (놓아도 이동 요청 안 보냄)
            if (wasMine && card.lockedBy == null && dragCard == view) {
                dragCard = null;
                view.setCursor(Cursor.getDefaultCursor());
                printDisplay("[알림] 5초 동안 옮기지 않아 카드 잠금이 풀렸습니다.");
            }
        }
    }

    // [15] 카드를 원래 칸에서 빼서 새 칸의 toIndex번째에 넣기
    private void moveCard(CardMove move) {
        CardView view = cardViews.get(move.cardId);
        GroupColumn from = findColumn(move.fromGroupId);
        GroupColumn to = findColumn(move.toGroupId);
        if (view == null || from == null || to == null) {
            return;
        }

        from.removeCard(view);
        to.addCard(view, move.toIndex);
        view.card.groupId = move.toGroupId;
    }

    // [14] 잠금 실패면 끌기 취소
    private void handleLockResult(LockResult result) {
        if (!result.granted) {
            printDisplay("[알림] " + result.holderName + "님이 옮기는 중인 카드입니다.");
            if (dragCard != null && dragCard.card.cardId.equals(result.cardId)) {
                dragCard.setCursor(Cursor.getDefaultCursor());
                dragCard = null;
            }
        }
    }

    // groupId로 칸 찾기 (null = 미분류)
    private GroupColumn findColumn(String groupId) {
        for (int i = 0; i < columns.size(); i++) {
            GroupColumn c = columns.get(i);
            if (groupId == null) {
                if (c.groupId == null) {
                    return c;
                }
            } else if (groupId.equals(c.groupId)) {
                return c;
            }
        }
        return null;
    }

    // 카드를 만들고 마우스로 끌 수 있게 연결
    private CardView createCardView(IdeaCard card) {
        final CardView view = new CardView(card, myName);

        view.addMouseListener(new MouseListener() {
            @Override
            public void mousePressed(MouseEvent e) { // 누르면 잠금 요청
                startDrag(view);
            }

            @Override
            public void mouseReleased(MouseEvent e) { // 놓으면 이동 요청
                endDrag(view, e.getXOnScreen(), e.getYOnScreen());
            }

            @Override
            public void mouseClicked(MouseEvent e) {

            }

            @Override
            public void mouseEntered(MouseEvent e) {

            }

            @Override
            public void mouseExited(MouseEvent e) {

            }
        });

        return view;
    }

    // [13] 카드를 누르면 서버에 잠금 요청
    private void startDrag(CardView view) {
        if (!joined) {
            return;
        }
        if (phaseIndex > 1) {
            printDisplay("[알림] 카드는 쓰기·묶기 단계에서만 옮길 수 있습니다.");
            return;
        }
        if (view.isLockedByOther(myName)) {
            printDisplay("[알림] " + view.card.lockedBy + "님이 옮기는 중인 카드입니다.");
            return;
        }

        dragCard = view;
        view.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        sendMessage(new LockRequest(view.card.cardId, "LOCK"));
    }

    // [15] 놓은 위치의 칸과 순서를 찾아 이동 요청, 제자리면 잠금 해제
    private void endDrag(CardView view, int screenX, int screenY) {
        if (dragCard != view) {
            return; // 잠금 실패 등으로 끌기가 취소됨
        }
        dragCard = null;
        view.setCursor(Cursor.getDefaultCursor());

        GroupColumn from = findColumn(view.card.groupId);
        GroupColumn to = null;
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).containsScreenX(screenX)) {
                to = columns.get(i);
                break;
            }
        }

        if (to == null || from == null) {
            sendMessage(new LockRequest(view.card.cardId, "UNLOCK")); // 칸 밖에 놓음
            return;
        }

        int toIndex = to.dropIndex(screenY, view);
        if (to == from && toIndex == from.indexOf(view)) {
            sendMessage(new LockRequest(view.card.cardId, "UNLOCK")); // 제자리
            return;
        }

        // 화면은 서버가 돌려준 CardMove를 받고 나서 바뀜
        sendMessage(new CardMove(view.card.cardId, from.groupId, to.groupId, toIndex));
    }

    private void updateTitle() {
        if (host) {
            frame.setTitle("BrainBoard - " + myName + " (방장)");
        } else {
            frame.setTitle("BrainBoard - " + myName);
        }
    }

    private void printDisplay(String msg) {
        display.append(msg + "\n");
        display.setCaretPosition(display.getDocument().getLength());
    }

    private void printActivity(String msg) {
        activity.append(msg + "\n");
        activity.setCaretPosition(activity.getDocument().getLength());
    }

    public static void main(String[] args) {
        new BrainBoardClient();
    }
}
