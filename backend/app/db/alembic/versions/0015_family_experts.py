"""Maga port M4: per-household lesson pack settings (on/off and use counts)."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0015_family_experts"
down_revision = "0014_family_medicines"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("family_households", sa.Column("expert_settings", sa.JSON(), nullable=True))


def downgrade() -> None:
    op.drop_column("family_households", "expert_settings")
