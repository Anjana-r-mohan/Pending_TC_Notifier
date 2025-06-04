package com.qatouch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.*;
import jakarta.mail.internet.*;

import java.io.BufferedReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Authenticator;
import java.net.HttpURLConnection;
import jakarta.mail.PasswordAuthentication;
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

    // Hardcoded project name mappings
    private static final Map<String, String> projectNameMap = Map.of(
            "VQE5", "BizomwebAll",
            "Gzdr", "BizomAppAll"
    );

    // Email config — UPDATE with your real credentials and recipient
    private static final String SMTP_HOST = "smtp.gmail.com";
    private static final String SMTP_PORT = "587";
    private static final String FROM_EMAIL = "anjana.mohan@mobisy.com";          // your Gmail address
    private static final String FROM_PASSWORD = "frkh rnpm kami sfdv ";          // your Gmail App Password
    private static final String TO_EMAIL = "qa@mobisy.com";              // recipient email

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

        // Send email with report
        sendEmailWithReport("Pending Test Cases Report (>72 hrs)", "PendingTestCasesReport.txt");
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

    private static void saveReportToFile(Map<String, Map<String, Map<String, Integer>>> data, Map<String, Integer> totalCounts) throws IOException {
        try (FileWriter writer = new FileWriter("PendingTestCasesReport.txt")) {
            writer.write("Pending Test Cases (>72 hrs)\n\n");

            for (String projectCode : data.keySet()) {
                String projectName = projectNameMap.getOrDefault(projectCode, projectCode);
                int total = totalCounts.getOrDefault(projectCode, 0);

                writer.write("Project: " + projectName + " (" + projectCode + ")\n");
                writer.write("Total Test Cases: " + total + "\n");
                writer.write("--------------------------------------------------\n");

                Map<String, Map<String, Integer>> authorMap = data.get(projectCode);

                for (String author : authorMap.keySet()) {
                    writer.write("Author: " + author + "\n");
                    Map<String, Integer> moduleMap = authorMap.get(author);

                    for (String module : moduleMap.keySet()) {
                        int count = moduleMap.get(module);
                        writer.write("  • " + module + " - " + count + " test case(s)\n");
                    }

                    writer.write("\n");
                }
            }
        }

        System.out.println("Full report generated in 'PendingTestCasesReport.txt'");
    }

    private static void sendEmailWithReport(String subject, String filePath) throws Exception {
        String content = new String(Files.readAllBytes(Paths.get(filePath)));

        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true"); // Enable STARTTLS
        props.put("mail.smtp.host", SMTP_HOST);
        props.put("mail.smtp.port", SMTP_PORT);

        // Provide Authenticator with username and password
        Session session = Session.getInstance(props,
                new jakarta.mail.Authenticator() {
                    @Override
                    protected PasswordAuthentication getPasswordAuthentication() {
                        return new PasswordAuthentication(FROM_EMAIL, FROM_PASSWORD);
                    }
                });

        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(FROM_EMAIL));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(TO_EMAIL));
        message.setSubject(subject);
        message.setText(content);

        Transport.send(message);
        System.out.println("Email sent successfully.");
    }
}