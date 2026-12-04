package world.chakchak;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import world.chakchak.domain.place.service.PlaceSearchClient;

/**
 * 실제 서버를 임의 포트로 띄우고 Testcontainers의 MySQL에 연결하는 통합 테스트에 붙인다.
 *
 * <p>아래 어노테이션들을 하나로 묶은 것이다. 테스트마다 따로 적으면 하나를 빠뜨리기 쉽고, 설정이 조금이라도 다르면 Spring이 서버와 DB 컨테이너를 테스트 클래스마다
 * 새로 띄워 느려진다. 이 어노테이션만 쓰면 모든 통합 테스트가 같은 설정을 써서 한 번 띄운 것을 재사용한다.
 *
 * <p>테스트 클래스에 @MockitoBean, @TestPropertySource, @Import를 따로 붙이면 그 클래스만 컨텍스트를 새로 띄운다. 가짜 객체가 필요하면
 * 여기에 추가하고, 테스트에서는 @Autowired로 받아 쓴다. 가짜 객체는 테스트가 끝날 때마다 초기화된다.
 *
 * <p>Google Places는 실제로 부르지 않도록 {@link PlaceSearchClient}를 가짜로 바꿔 둔다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
@ActiveProfiles("test")
@MockitoBean(types = PlaceSearchClient.class)
public @interface IntegrationTest {}
