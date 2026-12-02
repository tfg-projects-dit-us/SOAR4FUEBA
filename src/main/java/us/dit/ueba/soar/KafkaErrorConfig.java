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
 * This file is part of SOAR4FUEBA - A SOAR solution based on BPM paradigm.
 */
package us.dit.ueba.soar;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import com.fasterxml.jackson.core.JacksonException;

import us.dit.ueba.soar.services.ocsf.OcsfValidationException;

/**
 * Tratamiento de los errores al procesar los mensajes recibidos por Kafka.
 * <p>
 * Por defecto, Spring Kafka reintenta 10 veces un mensaje cuyo procesamiento lanza una excepción. Con Kogito, cada
 * intento arranca una instancia nueva del proceso. Tiene sentido reintentar ante fallos transitorios, pero no cuando
 * el mensaje en sí es incorrecto, porque fallará siempre igual:
 * <ul>
 * <li>{@link OcsfValidationException}: el evento no cumple el esquema OCSF (lo comprueba, p.ej.,
 * {@code LogsService});</li>
 * <li>{@link JacksonException}: el mensaje no es JSON o {@code data} no encaja con el tipo de la variable del
 * proceso.</li>
 * </ul>
 * Con estas excepciones el mensaje se registra en el log y se descarta a la primera. La excepción llega envuelta
 * (en {@code ProcessInstanceExecutionException}...), pero el manejador busca también entre las causas.
 * <p>
 * El addon de mensajería de Kogito declara su propia {@code kafkaListenerContainerFactory}, la que usan sus
 * {@code @KafkaListener}, y esa factoría no recoge el {@code CommonErrorHandler} que configura Spring Boot. Por eso
 * el manejador se le asigna con un {@link BeanPostProcessor}.
 */
@Configuration
public class KafkaErrorConfig {

    /** Reintentos (sin espera) para el resto de errores, los mismos que Spring Kafka aplica por defecto. */
    private static final long REINTENTOS = 9;

    /** Estático: los {@link BeanPostProcessor} se crean antes que el resto de beans. */
    @Bean
    static BeanPostProcessor kafkaErrorHandlerPostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof AbstractKafkaListenerContainerFactory<?, ?, ?> factory) {
                    factory.setCommonErrorHandler(errorHandler());
                }
                return bean;
            }
        };
    }

    static DefaultErrorHandler errorHandler() {
        DefaultErrorHandler handler = new DefaultErrorHandler(new FixedBackOff(0L, REINTENTOS));
        handler.addNotRetryableExceptions(OcsfValidationException.class, JacksonException.class);
        return handler;
    }
}
