package edu.uclm.esi.tysweb.beusu;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:beusu-context;MODE=MySQL;NON_KEYWORDS=USER",
	"spring.datasource.username=sa",
	"spring.datasource.password=",
	"spring.sql.init.mode=never",
	"spring.jpa.hibernate.ddl-auto=create-drop"
})
class BeusuApplicationTests {

	@Test
	void contextLoads() {
	}

}
