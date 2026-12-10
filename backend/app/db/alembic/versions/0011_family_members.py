"""B31: several family members per household (one JSON entry, one token hash each)."""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op

revision = "0011_family_members"
down_revision = "0010_family_contact_number"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("family_households", sa.Column("caregivers", sa.JSON(), nullable=True))


def downgrade() -> None:
    op.drop_column("family_households", "caregivers")
