package com.exemple.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "management.endpoint.gateway.access=unrestricted",
        "management.endpoints.web.exposure.include=gateway,health,info",
        "eureka.client.enabled=false"
    })
class GatewayServiceApplicationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private GatewayProperties gatewayProperties;

    @Test
    void testActuatorRoutes() {
        try {
            Class<?> endpoint = Class.forName("org.springframework.cloud.gateway.actuate.GatewayControllerEndpoint");
            System.out.println("Is GatewayControllerEndpoint bean present: " + applicationContext.getBeanNamesForType(endpoint).length);
        } catch (ClassNotFoundException e) {
            System.out.println("GatewayControllerEndpoint NOT found: " + e.getMessage());
        }

        WebTestClient client = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();

        client.get()
                .uri("/actuator")
                .exchange()
                .expectBody(String.class)
                .consumeWith(response -> {
                    System.out.println("Actuator /actuator response: " + response.getResponseBody());
                });

        client.get()
                .uri("/actuator/gateway/routes")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .consumeWith(response -> {
                    System.out.println("Actuator /actuator/gateway/routes response status: " + response.getStatus());
                    System.out.println("Actuator /actuator/gateway/routes response body: " + response.getResponseBody());
                });
    }

    @Test
    void historiqueServicePrefixRouteStripsThePrefix() {
        RouteDefinition route = gatewayProperties.getRoutes().stream()
                .filter(candidate -> candidate.getId().equals("route-historique-service"))
                .findFirst()
                .orElseThrow();

        assertEquals("/historique-service/**", route.getPredicates().get(0).getArgs().values().iterator().next());
        assertEquals("StripPrefix", route.getFilters().get(0).getName());
        assertEquals("1", route.getFilters().get(0).getArgs().values().iterator().next());
    }
}
