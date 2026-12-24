package com.bamdoliro.maru.application.form;

import com.bamdoliro.maru.domain.form.domain.Form;
import com.bamdoliro.maru.domain.form.domain.type.FormStatus;
import com.bamdoliro.maru.domain.form.service.AssignExaminationNumberService;
import com.bamdoliro.maru.domain.form.service.CalculateFormScoreService;
import com.bamdoliro.maru.domain.user.domain.User;
import com.bamdoliro.maru.infrastructure.persistence.form.FormRepository;
import com.bamdoliro.maru.infrastructure.persistence.user.UserRepository;
import com.bamdoliro.maru.shared.config.DatabaseClearExtension;
import com.bamdoliro.maru.shared.fixture.FormFixture;
import com.bamdoliro.maru.shared.fixture.UserFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ActiveProfiles("test")
@ExtendWith(DatabaseClearExtension.class)
@SpringBootTest
class UpdateSecondRoundScoreUseCaseTest {

    /**
     * 수험번호 -> 면접번호. 면접번호는 xlsx/2차전형점수.xlsx에 적힌 번호와 같아야 한다.
     */
    private static final Map<Long, String> INTERVIEW_NUMBERS = Map.of(
            121001L, "111001",
            121002L, "111002",
            222001L, "212001",
            222002L, "212002"
    );

    @Autowired
    private UpdateSecondRoundScoreUseCase updateSecondRoundScoreUseCase;

    @Autowired
    private FormRepository formRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CalculateFormScoreService calculateFormScoreService;

    @Autowired
    private SelectFirstPassUseCase selectFirstPassUseCase;

    @Autowired
    private AssignExaminationNumberService assignExaminationNumberService;

    @BeforeEach
    void setUp() {
        List<User> userList = userRepository.saveAll(
                UserFixture.generateUserList(UserFixture.APPLICANT_COUNT)
        );
        List<Form> formList = FormFixture.generateBusanFormList(userList);
        formList.forEach(form -> {
            assignExaminationNumberService.execute(form);
            form.approve();
            calculateFormScoreService.execute(form);
            if (INTERVIEW_NUMBERS.containsKey(form.getExaminationNumber())) {
                form.assignInterviewNumber(INTERVIEW_NUMBERS.get(form.getExaminationNumber()));
                formRepository.save(form);
            }
        });
        selectFirstPassUseCase.execute();
    }

    @Test
    void 정상적으로_2차전형_점수를_입력한다() throws IOException {
        // given
        File file = new ClassPathResource("xlsx/2차전형점수.xlsx").getFile();
        MockMultipartFile multipartFile = new MockMultipartFile("test.xlsx", new FileInputStream(file));

        // when
        updateSecondRoundScoreUseCase.execute(multipartFile);

        // then
        List<Form> formList = formRepository.findByStatus(FormStatus.FIRST_PASSED).stream()
                .sorted(Comparator.comparing(Form::getInterviewNumber))
                .toList();
        assertEquals(3, formList.size());
        assertEquals(40, formList.get(0).getScore().getSelfDirectedScore());
        assertEquals(20, formList.get(0).getScore().getPersonalityScore());
        assertEquals(35, formList.get(1).getScore().getSelfDirectedScore());
        assertEquals(15, formList.get(1).getScore().getPersonalityScore());
        assertEquals(10, formList.get(2).getScore().getSelfDirectedScore());
        assertEquals(10, formList.get(2).getScore().getPersonalityScore());
    }
}