import javax.swing.*;
import java.awt.*;

/**
 * 기사 정보·전담 버스 수정: 성함, 연락처, 비밀번호 재설정(빈칸이면 그대로), 차량번호, 좌석 정원.
 * 비밀번호를 바꾸면 그 기사로 로그인해 있는 앱은 로그아웃된다.
 */
public class DriverBusEditDialog extends JDialog {

    public DriverBusEditDialog(Frame owner, ShuttleAdminService service, ShuttleServer server, String driverId,
                               String name, String phone, String plate, String capacity, Runnable onSaved) {
        super(owner, "기사 정보 수정 - " + driverId, true);
        setSize(440, 400);
        setLocationRelativeTo(owner);
        setLayout(new BorderLayout(10, 10));

        JLabel header = new JLabel("  기사 [" + driverId + "] 정보 및 전담 차량 수정");
        header.setFont(new Font("맑은 고딕", Font.BOLD, 15));
        header.setOpaque(true);
        header.setBackground(new Color(30, 39, 46));
        header.setForeground(Color.WHITE);
        header.setPreferredSize(new Dimension(0, 42));
        add(header, BorderLayout.NORTH);

        JTextField txtName = new JTextField(name);
        JTextField txtPhone = new JTextField(phone);
        JPasswordField txtPassword = new JPasswordField();
        JTextField txtPlate = new JTextField("미배정".equals(plate) ? "" : plate);
        int cap;
        try {
            cap = Integer.parseInt(capacity);
        } catch (NumberFormatException e) {
            cap = 45;
        }
        JSpinner spnCapacity = new JSpinner(new SpinnerNumberModel(cap, 1, 100, 1));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(6, 16, 6, 16));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 4, 5, 4);
        c.fill = GridBagConstraints.HORIZONTAL;
        Object[][] rows = {
                {"기사 성함 *:", txtName},
                {"연락처 *:", txtPhone},
                {"새 비밀번호:", txtPassword},
                {"차량번호 *:", txtPlate},
                {"좌석 정원 (명):", spnCapacity},
        };
        for (int i = 0; i < rows.length; i++) {
            c.gridy = i;
            c.gridx = 0;
            c.weightx = 0;
            form.add(new JLabel((String) rows[i][0]), c);
            c.gridx = 1;
            c.weightx = 1;
            form.add((Component) rows[i][1], c);
        }
        c.gridy = rows.length;
        c.gridx = 0;
        c.gridwidth = 2;
        JLabel hint = new JLabel("<html><font color='#596579'>※ 새 비밀번호는 바꿀 때만 입력하세요 (빈칸이면 그대로).<br>"
                + "※ 비밀번호를 바꾸면 이 기사로 로그인한 앱은 로그아웃됩니다.</font></html>");
        form.add(hint, c);
        add(form, BorderLayout.CENTER);

        JButton btnSave = new JButton("저장");
        btnSave.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnSave.setBackground(new Color(46, 204, 113));
        btnSave.setForeground(Color.WHITE);
        JButton btnCancel = new JButton("취소");
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(btnSave);
        buttons.add(btnCancel);
        add(buttons, BorderLayout.SOUTH);

        btnCancel.addActionListener(e -> dispose());
        btnSave.addActionListener(e -> {
            try {
                boolean passwordChanged = service.updateDriverAndBus(driverId, txtName.getText(), txtPhone.getText(),
                        new String(txtPassword.getPassword()), txtPlate.getText(), (Integer) spnCapacity.getValue());
                if (passwordChanged) {
                    server.forceLogoutDriver(driverId, "관리자가 비밀번호를 바꿨습니다. 새 비밀번호로 다시 로그인해 주세요.");
                }
                JOptionPane.showMessageDialog(this, "기사 정보가 수정되었습니다."
                        + (passwordChanged ? "\n(비밀번호를 바꿔 로그인 중이던 기사 앱은 로그아웃됩니다.)" : ""));
                if (onSaved != null) onSaved.run();
                dispose();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "수정 오류: " + ex.getMessage(), "입력/DB 오류", JOptionPane.ERROR_MESSAGE);
            }
        });
    }
}
