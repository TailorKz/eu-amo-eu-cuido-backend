package com.ipora.api;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:contexto;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "aws.accessKeyId=teste",
        "aws.secretAccessKey=teste",
        "aws.region=us-east-1",
        "aws.s3.bucket=teste",
        "twilio.account.sid=teste",
        "twilio.auth.token=teste",
        "twilio.phone.number=+5500000000000",
        "twilio.whatsapp.number=whatsapp:+550000000000",
        "twilio.whatsapp.content.sid=HX00000000000000000000000000000000",
        "api.security.token.secret=segredo-de-teste-com-48-caracteres-para-o-token"
})
class ApiApplicationTests {

	@Test
	void contextLoads() {
	}

}
