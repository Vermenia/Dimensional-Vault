package com.vermenia.dimensionalvault.storage;

import com.vermenia.dimensionalvault.DimensionalVault;
import java.util.UUID;

public final class VaultDataFormat {
    public static final int CURRENT_VERSION = 2;
    public static final String LEGACY_FILE_NAME = DimensionalVault.MODID + "_vaults";
    private static final String FILE_PREFIX = DimensionalVault.MODID + "_vault_";

    private VaultDataFormat() {
    }

    public static String dedicatedFileName(UUID storageId) {
        return FILE_PREFIX + storageId.toString().replace("-", "");
    }
}
