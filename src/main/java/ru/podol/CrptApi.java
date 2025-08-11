package ru.podol;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class CrptApi {
    private static final String DOCUMENT_FORMAT_MANUAL = "MANUAL";
    private static final String DOCUMENT_TYPE_LP_INTRODUCE_GOODS = "LP_INTRODUCE_GOODS";

    private final HttpClient httpClient;
    private final ObjectMapper mapper;
    private final String baseUrl;
    private final Semaphore permits;
    private final int requestLimit;
    private final TimeUnit timeUnit;
    private final ScheduledExecutorService scheduler;

    private final String authToken;

    public HttpResponse<String> createProductInputDocument(Object document,
                                                           String productGroup,
                                                           String signatureBase64){
        try {
            permits.acquire();

            String JsonDocument = mapper.writeValueAsString(document);
            String Base64Document = Base64.getEncoder()
                    .encodeToString(JsonDocument.getBytes(StandardCharsets.UTF_8));

            DocumentCreateRequest requestBody = new DocumentCreateRequest(
                    DOCUMENT_FORMAT_MANUAL,
                    Base64Document,
                    productGroup,
                    signatureBase64,
                    DOCUMENT_TYPE_LP_INTRODUCE_GOODS
            );

            String json = mapper.writeValueAsString(requestBody);
            String encodedProductGroup = URLEncoder.encode(productGroup, StandardCharsets.UTF_8);
            URI uri = URI.create(baseUrl + "/api/v3/lk/documents/create?pg=" + encodedProductGroup);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(uri)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + authToken)
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            HttpResponse<String> response = httpClient
                    .send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() >= 400) {
                throw new IOException("HTTP error: " + response.statusCode() + " Body: " + response.body());
            }

            return response;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Thread was interrupted", e);
        } catch (IOException e) {
            System.err.println("IO Exception: " + e.getMessage());
            throw new RuntimeException("Failed to create product input document", e);
        }
    }

    public CrptApi(TimeUnit timeUnit, int requestLimit,
                   String baseUrl, String authToken) {
        if(requestLimit <= 0) {
            throw new IllegalArgumentException("requestLimit must be > 0");
        }
        this.timeUnit = timeUnit;
        this.requestLimit = requestLimit;
        this.baseUrl = baseUrl;
        this.authToken = authToken;
        this.httpClient = HttpClient.newHttpClient();
        this.mapper = new ObjectMapper();

        this.permits = new Semaphore(requestLimit, true);
        this.scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleAtFixedRate(() -> {
            int deficit = requestLimit - permits.availablePermits();
            if (deficit > 0) {
                permits.release(deficit);
            }
        }, timeUnit.toMillis(1), timeUnit.toMillis(1), TimeUnit.MILLISECONDS);
    }

    private static class DocumentCreateRequest {
        public String document_format;
        public String product_document;
        public String product_group;
        public String signature;
        public String type;

        public DocumentCreateRequest(String document_format, String product_document,
                                     String product_group, String signature, String type) {
            this.document_format = document_format;
            this.product_document = product_document;
            this.product_group = product_group;
            this.signature = signature;
            this.type = type;
        }
    }
}

