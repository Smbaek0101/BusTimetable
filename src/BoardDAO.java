import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 앱(학생·기사)이 보는 공지·게시판 DB 처리. (소켓 통신 명세서 7장)
 *  - 공지: notice 테이블 (발송 완료 is_sent = 1 만)
 *  - 게시글: board_post 테이블 (INQUIRY 건의 / LOST_ITEM 분실물 / ETC 기타)
 */
public class BoardDAO {

    public static class NoticeRow {
        public int noticeId;
        public String title;
        public String content;
        public String createdAt;   // yyyy-MM-dd HH:mm
    }

    /** 관리자 공지 목록용 (발송 전 예약 공지 포함) */
    public static class NoticeAdminRow {
        public int noticeId;
        public String title;
        public String content;
        public String createdAt;      // yyyy-MM-dd HH:mm
        public boolean scheduled;
        public String scheduledTime;  // HH:mm (예약 공지만)
        public boolean sent;
    }

    public static class PostRow {
        public int postId;
        public String category;
        public String title;
        public String content;     // 목록 조회에서는 null
        public String authorName;
        public String authorRole;
        public String createdAt;   // yyyy-MM-dd HH:mm
    }

    /** 발송 완료된 공지, 최신순 */
    public List<NoticeRow> selectSentNotices(int limit) throws SQLException {
        String sql = "SELECT notice_id, title, content, DATE_FORMAT(created_at, '%Y-%m-%d %H:%i') AS created " +
                "FROM notice WHERE is_sent = 1 ORDER BY created_at DESC, notice_id DESC LIMIT ?";
        List<NoticeRow> list = new ArrayList<>();
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    NoticeRow n = new NoticeRow();
                    n.noticeId = rs.getInt("notice_id");
                    n.title = rs.getString("title");
                    n.content = rs.getString("content");
                    n.createdAt = rs.getString("created");
                    list.add(n);
                }
            }
        }
        return list;
    }

    /** 관리자 화면: 모든 공지 (예약 대기 포함), 최신순 */
    public List<NoticeAdminRow> selectAllNoticesForAdmin() throws SQLException {
        String sql = "SELECT notice_id, title, content, DATE_FORMAT(created_at, '%Y-%m-%d %H:%i') AS created, " +
                "       is_scheduled, DATE_FORMAT(scheduled_time, '%H:%i') AS st, is_sent " +
                "FROM notice ORDER BY notice_id DESC";
        List<NoticeAdminRow> list = new ArrayList<>();
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                NoticeAdminRow n = new NoticeAdminRow();
                n.noticeId = rs.getInt("notice_id");
                n.title = rs.getString("title");
                n.content = rs.getString("content");
                n.createdAt = rs.getString("created");
                n.scheduled = rs.getBoolean("is_scheduled");
                n.scheduledTime = rs.getString("st");
                n.sent = rs.getBoolean("is_sent");
                list.add(n);
            }
        }
        return list;
    }

    /** 공지 삭제. 지웠으면 true */
    public boolean deleteNotice(int noticeId) throws SQLException {
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM notice WHERE notice_id = ?")) {
            ps.setInt(1, noticeId);
            return ps.executeUpdate() > 0;
        }
    }

    public NoticeRow selectNotice(int noticeId) throws SQLException {
        String sql = "SELECT notice_id, title, content, DATE_FORMAT(created_at, '%Y-%m-%d %H:%i') AS created " +
                "FROM notice WHERE notice_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, noticeId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                NoticeRow n = new NoticeRow();
                n.noticeId = rs.getInt("notice_id");
                n.title = rs.getString("title");
                n.content = rs.getString("content");
                n.createdAt = rs.getString("created");
                return n;
            }
        }
    }

    /**
     * 예약 시각이 된 미발송 예약 공지를 발송 완료(is_sent = 1)로 바꾸고 그 공지들을 돌려준다.
     * 예약 시각(scheduled_time)은 시각만 있으므로 "등록한 날 + 그 시각"에 보낸다.
     * 등록할 때 이미 지난 시각이었다면(예: 21:00 에 08:00 예약) 다음 날 그 시각에 보낸다.
     */
    public List<NoticeRow> releaseDueNotices() throws SQLException {
        String dueSql = "SELECT notice_id FROM notice WHERE is_scheduled = 1 AND is_sent = 0 AND scheduled_time IS NOT NULL " +
                "AND TIMESTAMP(DATE(created_at), scheduled_time) " +
                "    + INTERVAL IF(scheduled_time < TIME(created_at), 1, 0) DAY <= NOW() ORDER BY notice_id";
        List<Integer> ids = new ArrayList<>();
        try (Connection conn = DBConnectionManager.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(dueSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) ids.add(rs.getInt(1));
            }
            try (PreparedStatement ps = conn.prepareStatement("UPDATE notice SET is_sent = 1 WHERE notice_id = ? AND is_sent = 0")) {
                for (int id : ids) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
            }
        }
        List<NoticeRow> list = new ArrayList<>();
        for (int id : ids) {
            NoticeRow n = selectNotice(id);
            if (n != null) list.add(n);
        }
        return list;
    }

    /**
     * 게시글 목록 (본문 제외), 최신순. category 가 null 이면 전체, beforeId 가 null 이면 처음부터.
     * limit + 1 개를 읽어 다음 페이지가 있는지 판단할 수 있게 그대로 돌려준다.
     */
    public List<PostRow> selectPosts(String category, Integer beforeId, int limit) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT post_id, category, title, author_name, author_role, " +
                "       DATE_FORMAT(created_at, '%Y-%m-%d %H:%i') AS created FROM board_post WHERE 1 = 1");
        if (category != null) sql.append(" AND category = ?");
        if (beforeId != null) sql.append(" AND post_id < ?");
        sql.append(" ORDER BY post_id DESC LIMIT ?");

        List<PostRow> list = new ArrayList<>();
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int i = 1;
            if (category != null) ps.setString(i++, category);
            if (beforeId != null) ps.setInt(i++, beforeId);
            ps.setInt(i, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(readPost(rs, false));
            }
        }
        return list;
    }

    /** 게시글 1건 (본문 포함). 없으면 null */
    public PostRow selectPost(int postId) throws SQLException {
        String sql = "SELECT post_id, category, title, content, author_name, author_role, " +
                "       DATE_FORMAT(created_at, '%Y-%m-%d %H:%i') AS created FROM board_post WHERE post_id = ?";
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, postId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? readPost(rs, true) : null;
            }
        }
    }

    /** 게시글 등록 후 저장된 글(번호·작성 시각 포함)을 돌려줌 */
    public PostRow insertPost(String category, String title, String content, String authorName, String authorRole)
            throws SQLException {
        String sql = "INSERT INTO board_post (category, title, content, author_name, author_role) VALUES (?, ?, ?, ?, ?)";
        int newId;
        try (Connection conn = DBConnectionManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, category);
            ps.setString(2, title);
            ps.setString(3, content);
            ps.setString(4, authorName);
            ps.setString(5, authorRole);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("게시글 번호를 받지 못했습니다.");
                newId = keys.getInt(1);
            }
        }
        return selectPost(newId);
    }

    private static PostRow readPost(ResultSet rs, boolean withContent) throws SQLException {
        PostRow p = new PostRow();
        p.postId = rs.getInt("post_id");
        p.category = rs.getString("category");
        p.title = rs.getString("title");
        if (withContent) p.content = rs.getString("content");
        p.authorName = rs.getString("author_name");
        p.authorRole = rs.getString("author_role");
        p.createdAt = rs.getString("created");
        return p;
    }
}
