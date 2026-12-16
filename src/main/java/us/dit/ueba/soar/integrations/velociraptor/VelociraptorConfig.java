/*
 * Copyright 2026 Universidad de Sevilla/Departamento de Ingeniería Telemática
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * This file is part of OpenC2Consumer, a SOAR4FUEBA (SOAR solution based on BPM paradigm) component
 */
package us.dit.ueba.soar.integrations.velociraptor;

import java.io.IOException;
import java.io.InputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;

import io.grpc.ChannelCredentials;
import io.grpc.Grpc;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.TlsChannelCredentials;

/**
 * Prepara el canal gRPC y los clientes que permiten enviar peticiones a Velociraptor.
 * <p>
 * La API gRPC de Velociraptor exige TLS mutuo: el cliente comprueba el certificado del
 * servidor y el servidor comprueba el certificado del cliente. El nombre (CN) del
 * certificado de cliente es el usuario con el que Velociraptor aplica los permisos.
 * Con {@code velociraptor.ssl=false} el canal se crea sin cifrado (solo para pruebas
 * contra un servidor que no use TLS).
 * <p>
 * Los certificados se indican como recursos de Spring, así que admiten tanto
 * {@code classpath:} como {@code file:}.
 * Esta configuración se utiliza cuando el perfil de Spring test no está activo.
 * @author Isabel Román
 */
@Configuration
@Profile("!test")
public class VelociraptorConfig {

    private static final Logger log = LoggerFactory.getLogger(VelociraptorConfig.class);

    // Dirección del servidor; si no se configura, se utiliza localhost.
    @Value("${velociraptor.host:localhost}")
    private String host;

    // Puerto de la API gRPC (sección API del server.config.yaml); por defecto 8001.
    @Value("${velociraptor.port:8001}")
    private int port;

    // Si es false, el canal no usa TLS.
    @Value("${velociraptor.ssl:true}")
    private boolean ssl;

    // Certificado en el que se confía para validar al servidor (el del servidor o el de la CA).
    @Value("${velociraptor.tls.trust-cert:}")
    private Resource trustCert;

    // Certificado de cliente de la API (client_cert de api.config.yaml).
    @Value("${velociraptor.tls.client-cert:}")
    private Resource clientCert;

    // Clave privada del certificado de cliente, en PEM PKCS#8 (BEGIN PRIVATE KEY).
    @Value("${velociraptor.tls.client-key:}")
    private Resource clientKey;

    // Nombre que se espera en el certificado del servidor; se conecta por IP y el certificado
    // está emitido para este nombre, por eso se indica aparte.
    @Value("${velociraptor.tls.authority:VelociraptorServer}")
    private String authority;

    /** Crea el canal hacia el servidor: con TLS mutuo si velociraptor.ssl=true, sin cifrado si no. */
    @Bean
    public ManagedChannel velociraptorChannel() throws IOException {
        if (!ssl) {
            log.warn("Canal gRPC con Velociraptor SIN TLS ({}:{})", host, port);
            return ManagedChannelBuilder.forAddress(host, port)
                    .usePlaintext()
                    .build();
        }

        log.info("Canal gRPC con Velociraptor con TLS mutuo ({}:{}, authority {})", host, port, authority);
        return Grpc.newChannelBuilderForAddress(host, port, tlsCredentials())
                .overrideAuthority(authority)
                .build();
    }

    /** Carga el certificado de confianza y el par certificado/clave del cliente. */
    private ChannelCredentials tlsCredentials() throws IOException {
        requireResource(trustCert, "velociraptor.tls.trust-cert");
        requireResource(clientCert, "velociraptor.tls.client-cert");
        requireResource(clientKey, "velociraptor.tls.client-key");

        try (InputStream trust = trustCert.getInputStream();
             InputStream cert = clientCert.getInputStream();
             InputStream key = clientKey.getInputStream()) {
            return TlsChannelCredentials.newBuilder()
                    .trustManager(trust)
                    .keyManager(cert, key)
                    .build();
        }
    }

    /** Falla al arrancar, con un mensaje claro, si falta un certificado. */
    private static void requireResource(Resource resource, String property) {
        if (resource == null || !resource.exists()) {
            throw new IllegalStateException("No se encuentra el fichero indicado en " + property
                    + (resource != null ? " (" + resource.getDescription() + ")" : ""));
        }
    }

    /** Crea el cliente que utiliza VqlService para enviar consultas y leer sus respuestas. */
    @Bean
    public APIGrpc.APIBlockingStub velociraptorBlockingStub(ManagedChannel channel) {
        return APIGrpc.newBlockingStub(channel);
    }

    /** Crea un cliente que recibe las respuestas mediante callbacks; VqlService no lo utiliza. */
    @Bean
    public APIGrpc.APIStub velociraptorAsyncStub(ManagedChannel channel) {
        return APIGrpc.newStub(channel);
    }
}
