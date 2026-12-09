"""Cloud vision selection (visual intelligence Phase 3).

The phone sends a redacted image crop plus a list of candidate ids it found on device; a vision
model may pick one id or abstain. It never returns trusted coordinates, never creates candidates.
Disabled by default (`vision_cloud_enabled=False`) until real on-device OCR/redaction is verified.
"""
