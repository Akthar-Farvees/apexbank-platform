-- One person, one verified profile. upper() because the trailing V or X of an old NIC is not case-sensitive.
CREATE UNIQUE INDEX uq_customer_verified_nic ON customer (upper(nic)) WHERE kyc_status = 'VERIFIED';
