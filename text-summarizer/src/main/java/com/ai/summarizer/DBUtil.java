package com.ai.summarizer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * 数据库工具类（共享连接，减少重复建连开销）
 */
public final class DBUtil {
    private static final String URL = "jdbc:h2:./summary_db;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false;CACHE_SIZE=8192";
    private static final String USER = "sa";
    private static final String PWD = "";

    private static volatile Connection sharedConn;

    private DBUtil() {}

    public static synchronized Connection getConn() throws SQLException {
        if (sharedConn == null || sharedConn.isClosed()) {
            sharedConn = DriverManager.getConnection(URL, USER, PWD);
        }
        return sharedConn;
    }

    public static void initTable() {
        String sql = "CREATE TABLE IF NOT EXISTS history(" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY," +
                "create_time VARCHAR(32)," +
                "input_text CLOB," +
                "summary CLOB," +
                "keywords CLOB)";
        try (Statement stmt = getConn().createStatement()) {
            stmt.execute(sql);
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public static void insertHistory(HistoryItem item) {
        String sql = "INSERT INTO history(create_time,input_text,summary,keywords) VALUES(?,?,?,?)";
        try (PreparedStatement pstmt = getConn().prepareStatement(sql)) {
            pstmt.setString(1, item.getTime());
            pstmt.setString(2, item.getInput());
            pstmt.setString(3, item.getSummary());
            pstmt.setString(4, String.join(",", item.getKeywords()));
            pstmt.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public static List<HistoryItem> queryAllHistory() {
        List<HistoryItem> list = new ArrayList<>();
        String sql = "SELECT create_time,input_text,summary,keywords FROM history ORDER BY id DESC";
        try (Statement stmt = getConn().createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            while (rs.next()) {
                String time = rs.getString("create_time");
                String input = rs.getString("input_text");
                String summary = rs.getString("summary");
                String kwStr = rs.getString("keywords");
                List<String> kws = List.of(kwStr.split(","));
                list.add(new HistoryItem(time, input, summary, kws));
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return list;
    }

    public static void clearAllHistory() {
        try (Statement stmt = getConn().createStatement()) {
            stmt.execute("TRUNCATE TABLE history");
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
}
