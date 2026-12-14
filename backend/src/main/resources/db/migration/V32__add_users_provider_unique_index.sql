ALTER TABLE users
    ADD CONSTRAINT uk_users_provider UNIQUE (auth_provider, provider_id);
