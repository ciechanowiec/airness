import * as migration_20260911_173624_initial from './20260911_173624_initial';
import * as migration_20261111_131844_media_object_key from './20261111_131844_media_object_key';
import * as migration_20261111_171218_audit_events from './20261111_171218_audit_events';
import * as migration_20261115_184906_posts_categories_site_settings from './20261115_184906_posts_categories_site_settings';
import * as migration_20261201_180618_oidc_accounts from './20261201_180618_oidc_accounts';
import * as migration_20261203_210409_test_email from './20261203_210409_test_email';

export const migrations = [
  {
    up: migration_20260911_173624_initial.up,
    down: migration_20260911_173624_initial.down,
    name: '20260911_173624_initial',
  },
  {
    up: migration_20261111_131844_media_object_key.up,
    down: migration_20261111_131844_media_object_key.down,
    name: '20261111_131844_media_object_key',
  },
  {
    up: migration_20261111_171218_audit_events.up,
    down: migration_20261111_171218_audit_events.down,
    name: '20261111_171218_audit_events',
  },
  {
    up: migration_20261115_184906_posts_categories_site_settings.up,
    down: migration_20261115_184906_posts_categories_site_settings.down,
    name: '20261115_184906_posts_categories_site_settings',
  },
  {
    up: migration_20261201_180618_oidc_accounts.up,
    down: migration_20261201_180618_oidc_accounts.down,
    name: '20261201_180618_oidc_accounts',
  },
  {
    up: migration_20261203_210409_test_email.up,
    down: migration_20261203_210409_test_email.down,
    name: '20261203_210409_test_email'
  },
];
