package com.brandhud.nick;

import com.brandhud.config.ConfigManager.NicknameConfig;
import com.brandhud.nick.NicknameManager.ValidationResult;
import com.brandhud.nick.NicknameManager.ValidationStatus;
import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NicknameManagerTest {

    private static final NicknameConfig SPACE_ALLOWED = new NicknameConfig(
            true,
            true,
            true,
            "",
            3,
            20,
            true,
            Pattern.compile("^[\\p{L}\\p{N}_ ]+$"),
            "^[\\p{L}\\p{N}_ ]+$"
    );

    private static final NicknameConfig NO_SPACES = new NicknameConfig(
            true,
            true,
            true,
            "",
            3,
            16,
            false,
            Pattern.compile("^[\\p{L}\\p{N}_]+$"),
            "^[\\p{L}\\p{N}_]+$"
    );

    @Test
    void enforcesLengthAndDisallowedCharacters() {
        ValidationResult tooShort = NicknameManager.validateNickname("Ab", false, SPACE_ALLOWED);
        assertEquals(ValidationStatus.INVALID_LENGTH, tooShort.status());

        ValidationResult tooLong = NicknameManager.validateNickname(
                "123456789012345678901", false, SPACE_ALLOWED);
        assertEquals(ValidationStatus.INVALID_LENGTH, tooLong.status());

        ValidationResult badChars = NicknameManager.validateNickname("Shadow@123", false, SPACE_ALLOWED);
        assertEquals(ValidationStatus.INVALID_CHARS, badChars.status());

        ValidationResult blockedSpace = NicknameManager.validateNickname("Safe Zone", false, NO_SPACES);
        assertEquals(ValidationStatus.INVALID_CHARS, blockedSpace.status());
    }

    @Test
    void blocksColorCodesWithoutPermissionAndMeasuresStrippedLengthWithPermission() {
        ValidationResult legacyBlocked = NicknameManager.validateNickname("&6Shadow", false, SPACE_ALLOWED);
        assertEquals(ValidationStatus.INVALID_CHARS, legacyBlocked.status());

        ValidationResult hexBlocked = NicknameManager.validateNickname("&#00E640Shadow", false, SPACE_ALLOWED);
        assertEquals(ValidationStatus.INVALID_CHARS, hexBlocked.status());

        ValidationResult mmBlocked = NicknameManager.validateNickname("<red>Shadow</red>", false, SPACE_ALLOWED);
        assertEquals(ValidationStatus.INVALID_CHARS, mmBlocked.status());

        // With color permission, visible length is 6 (Shadow), well within maxLength=20
        ValidationResult allowedMm = NicknameManager.validateNickname(
                "<gradient:#FFFFFF:#00E640>Shadow</gradient>", true, SPACE_ALLOWED);
        assertEquals(ValidationStatus.VALID, allowedMm.status());
        assertEquals("<gradient:#FFFFFF:#00E640>Shadow</gradient>", allowedMm.storedNickname());
        assertEquals("Shadow", allowedMm.plainNickname());

        // Hidden color tags can't make a 2-letter visible nick pass minLength=3
        ValidationResult emptyColorAbuse = NicknameManager.validateNickname("&aHi", true, SPACE_ALLOWED);
        assertEquals(ValidationStatus.INVALID_LENGTH, emptyColorAbuse.status());
    }

    @Test
    void supportsArabicAndSpaceNicknamesCleanly() {
        ValidationResult arabic = NicknameManager.validateNickname("الأسطورة سيف", false, SPACE_ALLOWED);
        assertEquals(ValidationStatus.VALID, arabic.status());
        assertEquals("الأسطورة سيف", arabic.storedNickname());
        assertEquals("الأسطورة سيف", arabic.plainNickname());
    }
}
