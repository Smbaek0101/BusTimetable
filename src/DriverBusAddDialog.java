import javax.swing.*;
import java.awt.*;

public class DriverBusAddDialog extends JDialog {

    private final ShuttleAdminService adminService;
    private final Runnable onSuccessCallback;

    private JTextField txtDriverId;
    private JPasswordField txtPassword;
    private JTextField txtName;
    private JTextField txtPhone;
    private JTextField txtPlateNumber;
    private JSpinner spnCapacity;

    public DriverBusAddDialog(Frame owner, ShuttleAdminService adminService, Runnable onSuccessCallback) {
        super(owner, "버스기사 및 전담 차량 1:1 신규 등록", true);
        this.adminService = adminService;
        this.onSuccessCallback = onSuccessCallback;

        initUI();
        pack();
        setMinimumSize(new Dimension(440, 380));
        setLocationRelativeTo(owner);
    }

    private void initUI() {
        setLayout(new BorderLayout(10, 10));
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(15, 18, 15, 18));

        // 상단 헤더
        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setBackground(new Color(47, 54, 64));
        headerPanel.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        JLabel lblHeader = new JLabel("⊕ 버스기사 & 전담 버스 1:1 등록");
        lblHeader.setFont(new Font("맑은 고딕", Font.BOLD, 15));
        lblHeader.setForeground(Color.WHITE);
        headerPanel.add(lblHeader, BorderLayout.WEST);
        add(headerPanel, BorderLayout.NORTH);

        // 중앙 입력 폼
        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Color.LIGHT_GRAY),
                BorderFactory.createEmptyBorder(14, 14, 14, 14)
        ));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;

        // [섹션 1] 기사 정보
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2;
        JLabel lblDriverSec = new JLabel("■ 버스기사 계정 및 인적사항");
        lblDriverSec.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        lblDriverSec.setForeground(new Color(41, 128, 185));
        formPanel.add(lblDriverSec, gbc);
        gbc.gridwidth = 1;
        row++;

        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.35;
        formPanel.add(new JLabel("기사 로그인 ID *:"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.65;
        txtDriverId = new JTextField();
        formPanel.add(txtDriverId, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("초기 비밀번호 *:"), gbc);
        gbc.gridx = 1;
        txtPassword = new JPasswordField("1234");
        formPanel.add(txtPassword, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("기사 성함 *:"), gbc);
        gbc.gridx = 1;
        txtName = new JTextField();
        formPanel.add(txtName, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("연락처 *:"), gbc);
        gbc.gridx = 1;
        txtPhone = new JTextField();
        txtPhone.setToolTipText("예: 010-1234-5678");
        formPanel.add(txtPhone, gbc);
        row++;

        // 구분선
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2;
        formPanel.add(new JSeparator(), gbc);
        gbc.gridwidth = 1;
        row++;

        // [섹션 2] 1:1 매칭 전담 차량 정보
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2;
        JLabel lblBusSec = new JLabel("■ 1:1 매칭 전담 버스 정보");
        lblBusSec.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        lblBusSec.setForeground(new Color(39, 174, 96));
        formPanel.add(lblBusSec, gbc);
        gbc.gridwidth = 1;
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("차량번호 *:"), gbc);
        gbc.gridx = 1;
        txtPlateNumber = new JTextField();
        txtPlateNumber.setToolTipText("예: 충남70자1234");
        formPanel.add(txtPlateNumber, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("좌석 정원 (명):"), gbc);
        gbc.gridx = 1;
        spnCapacity = new JSpinner(new SpinnerNumberModel(45, 10, 80, 1));
        formPanel.add(spnCapacity, gbc);

        add(formPanel, BorderLayout.CENTER);

        // 하단 버튼
        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 5));
        JButton btnSave = new JButton("💾 등록하기");
        JButton btnCancel = new JButton("취소");

        btnSave.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnSave.setBackground(new Color(46, 204, 113));
        btnSave.setForeground(Color.WHITE);
        btnSave.setFocusPainted(false);

        btnCancel.setFont(new Font("맑은 고딕", Font.PLAIN, 13));

        btnSave.addActionListener(e -> handleSave());
        btnCancel.addActionListener(e -> dispose());

        btnPanel.add(btnSave);
        btnPanel.add(btnCancel);
        add(btnPanel, BorderLayout.SOUTH);
    }

    private void handleSave() {
        try {
            String driverId = txtDriverId.getText().trim();
            String password = new String(txtPassword.getPassword()).trim();
            String name = txtName.getText().trim();
            String phone = txtPhone.getText().trim();
            String plateNumber = txtPlateNumber.getText().trim();
            int capacity = (Integer) spnCapacity.getValue();

            adminService.registerDriverAndBus(driverId, password, name, phone, plateNumber, capacity);

            JOptionPane.showMessageDialog(this,
                    "[" + name + " 기사 / " + plateNumber + "] 1:1 매칭 등록이 완료되었습니다.");
            if (onSuccessCallback != null) {
                onSuccessCallback.run();
            }
            dispose();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "등록 오류: " + ex.getMessage(),
                    "입력/DB 오류",
                    JOptionPane.ERROR_MESSAGE);
        }
    }
}