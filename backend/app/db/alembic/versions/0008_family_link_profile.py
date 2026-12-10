"""Family Link: caregiver relation, language and one-shot connected notice."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0008_family_link_profile"
down_revision = "0007_safety_events"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("family_households", sa.Column("caregiver_relation", sa.String(24)))
    op.add_column("family_households", sa.Column("caregiver_lang", sa.String(4)))
    op.add_column(
        "family_households",
        sa.Column(
            "connected_notice_pending", sa.Boolean(), nullable=False, server_default=sa.false()
        ),
    )


def downgrade() -> None:
    op.drop_column("family_households", "connected_notice_pending")
    op.drop_column("family_households", "caregiver_lang")
    op.drop_column("family_households", "caregiver_relation")
