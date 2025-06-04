package com.qatouch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.*;
import jakarta.mail.internet.*;

import java.io.BufferedReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

public class TcReviwer {
    private static final String DOMAIN_HEADER = "mobisy";
    private static final String API_TOKEN = "e54cc87107d34dd66e463df7e9d77673d85b3319a428a213dc2bef81fa5665d5";
    private static final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Map<String, String> projectNameMap = Map.of(
            "VQE5", "BizomwebAll",
            "Gzdr", "BizomAppAll"
    );

    private static final String SMTP_HOST = "smtp.gmail.com";
    private static final String SMTP_PORT = "587";
    private static final String FROM_EMAIL = "anjana.mohan@mobisy.com";
    private static final String FROM_PASSWORD = "frkh rnpm kami sfdv ";
    private static final String TO_EMAIL = "anjana.mohan@mobisy.com";

    public static void main(String[] args) throws Exception {
        Map<String, Map<String, Map<String, Integer>>> fullProjectData = new LinkedHashMap<>();
        Map<String, Integer> totalCounts = new HashMap<>();

        for (String projectCode : projectNameMap.keySet()) {
            Map<String, Map<String, Integer>> groupedData = new HashMap<>();
            int currentPage = 1;
            int totalCases = 0;
            LocalDateTime now = LocalDateTime.now();

            while (true) {
                String jsonResponse = getApiResponse(projectCode, currentPage);
                if (jsonResponse == null) break;

                ObjectMapper mapper = new ObjectMapper();
                JsonNode root = mapper.readTree(jsonResponse);
                JsonNode data = root.get("data");

                if (data == null || !data.isArray() || data.size() == 0) break;

                for (JsonNode testcase : data) {
                    String moduleName = testcase.get("module name").asText();
                    String author = testcase.get("created by").asText();
                    String createdDateStr = testcase.get("created date").asText();

                    LocalDateTime createdDate = LocalDateTime.parse(createdDateStr, formatter);
                    long hoursElapsed = Duration.between(createdDate, now).toHours();

                    if (hoursElapsed > 72) {
                        groupedData
                                .computeIfAbsent(author, a -> new HashMap<>())
                                .merge(moduleName, 1, Integer::sum);
                        totalCases++;
                    }
                }
                currentPage++;
            }

            fullProjectData.put(projectCode, groupedData);
            totalCounts.put(projectCode, totalCases);
        }

        // Save report file
        saveReportToFile(fullProjectData, totalCounts);

        // Send email with report - now passing fullProjectData as parameter
        sendEmailWithReport("Unreviewed test cases older than 72 hours - QA touch",
                "PendingTestCasesReport.txt",
                fullProjectData);
    }

    private static String getApiResponse(String projectCode, int page) {
        try {
            String urlWithPage = "https://api.qatouch.com/api/v1/getAllTestCases/" + projectCode +
                    "?approvalstatus=pending&page=" + page;
            URL url = new URL(urlWithPage);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();

            conn.setRequestMethod("GET");
            conn.setRequestProperty("domain", DOMAIN_HEADER);
            conn.setRequestProperty("api-token", API_TOKEN);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);

            int responseCode = conn.getResponseCode();
            if (responseCode != 200) {
                System.err.println("HTTP GET failed with code: " + responseCode + " for project " + projectCode + " page " + page);
                return null;
            }

            BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            StringBuilder response = new StringBuilder();
            String line;

            while ((line = in.readLine()) != null) {
                response.append(line);
            }

            in.close();
            return response.toString();

        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    private static void saveReportToFile(Map<String, Map<String, Map<String, Integer>>> data,
                                         Map<String, Integer> totalCounts) throws IOException {
        try (FileWriter writer = new FileWriter("PendingTestCasesReport.txt")) {
            writer.write("Unreviewed test cases older than 72 hours\n\n");

            for (String projectCode : data.keySet()) {
                String projectName = projectNameMap.getOrDefault(projectCode, projectCode);
                int total = totalCounts.getOrDefault(projectCode, 0);

                writer.write(String.format("Project: %s (%s)\n", projectName, projectCode));
                writer.write(String.format("Total Test Cases: %d\n", total));
                writer.write("------------------------------------------------------------\n");
                writer.write(String.format("| %-15s | %-45s | %5s |\n", "Author", "Module Name", "Count"));
                writer.write("------------------------------------------------------------\n");

                Map<String, Map<String, Integer>> authorMap = data.get(projectCode);

                for (String author : authorMap.keySet()) {
                    Map<String, Integer> moduleMap = authorMap.get(author);
                    boolean isFirstRow = true;

                    for (String module : moduleMap.keySet()) {
                        int count = moduleMap.get(module);
                        if (isFirstRow) {
                            writer.write(String.format("| %-15s | %-45s | %5d |\n", author, module, count));
                            isFirstRow = false;
                        } else {
                            writer.write(String.format("| %-15s | %-45s | %5d |\n", "", module, count));
                        }
                    }
                }

                writer.write("------------------------------------------------------------\n\n");
            }
        }

        System.out.println("Report generated and saved to 'PendingTestCasesReport.txt'");
    }

    private static void sendEmailWithReport(String subject, String filePath,
                                            Map<String, Map<String, Map<String, Integer>>> fullProjectData) throws Exception {
        StringBuilder html = new StringBuilder();
        html.append("<html><body>");
        html.append("<h2>Unreviewed test cases older than 72 hours</h2>");

        for (String projectCode : projectNameMap.keySet()) {
            String projectName = projectNameMap.get(projectCode);
            int total = Files.readString(Paths.get(filePath)).contains(projectCode)
                    ? Integer.parseInt(Files.readString(Paths.get(filePath))
                    .split("Project: " + projectName)[1]
                    .split("Total Test Cases:")[1]
                    .split("\n")[0].trim())
                    : 0;

            html.append("<h3>Project: ").append(projectName).append(" (").append(projectCode).append(")</h3>");
            html.append("<p><strong>Total Test Cases:</strong> ").append(total).append("</p>");

            html.append("<table border='1' cellpadding='6' cellspacing='0' style='border-collapse: collapse; font-family: Arial; font-size: 14px;'>");
            html.append("<tr style='background-color:#f2f2f2;'>")
                    .append("<th>Author</th>")
                    .append("<th>Module Name</th>")
                    .append("<th>Count</th>")
                    .append("</tr>");

            Map<String, Map<String, Integer>> authorMap = fullProjectData.get(projectCode);
            if (authorMap != null) {
                for (String author : authorMap.keySet()) {
                    Map<String, Integer> moduleMap = authorMap.get(author);
                    boolean isFirstRow = true;

                    for (Map.Entry<String, Integer> entry : moduleMap.entrySet()) {
                        html.append("<tr>");
                        if (isFirstRow) {
                            html.append("<td rowspan='").append(moduleMap.size()).append("'>")
                                    .append(author).append("</td>");
                            isFirstRow = false;
                        }
                        html.append("<td>").append(entry.getKey()).append("</td>")
                                .append("<td align='center'>").append(entry.getValue()).append("</td>")
                                .append("</tr>");
                    }
                }
            }

            html.append("</table><br><br>");
        }

        html.append("</body></html>");

        // SMTP Setup
        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.host", SMTP_HOST);
        props.put("mail.smtp.port", SMTP_PORT);

        Session session = Session.getInstance(props, new jakarta.mail.Authenticator() {
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(FROM_EMAIL, FROM_PASSWORD);
            }
        });

        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(FROM_EMAIL));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(TO_EMAIL));
        message.setSubject(subject);
        message.setContent(html.toString(), "text/html");

        Transport.send(message);
        System.out.println("Email sent successfully.");
    }
}