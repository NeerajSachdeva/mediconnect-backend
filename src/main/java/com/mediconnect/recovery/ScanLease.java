package com.mediconnect.recovery;

import java.util.UUID;

/** Identity of the worker holding the scan lease; used to fence every checkpoint write. */
public record ScanLease(String owner, UUID runId) {
}
