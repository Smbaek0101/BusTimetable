import javax.swing.*;

public class Main {
    public static void main(String[] args) {
        // 확인·질문 창 버튼을 한글로 (기본값은 OK / Yes / No / Cancel)
        UIManager.put("OptionPane.okButtonText", "확인");
        UIManager.put("OptionPane.yesButtonText", "예");
        UIManager.put("OptionPane.noButtonText", "아니오");
        UIManager.put("OptionPane.cancelButtonText", "취소");

        SwingUtilities.invokeLater(() -> {
            new AdminDashboardFrame().setVisible(true);
        });
    }
}
