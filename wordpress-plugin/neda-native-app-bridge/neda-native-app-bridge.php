<?php
/**
 * Plugin Name: Neda Native App Bridge
 * Description: Optional helper for the Neda Android WebView app: remembers native-app mode and suppresses PWA install prompts in that mode.
 * Version: 1.0.0
 * Author: Neda SiahKoka
 * Requires at least: 6.0
 * Requires PHP: 7.4
 */
if (!defined('ABSPATH')) {
    exit;
}

final class Neda_Native_App_Bridge {
    const COOKIE = 'neda_native_app';

    public static function init() {
        add_action('init', [__CLASS__, 'capture_app_mode'], 1);
        add_filter('body_class', [__CLASS__, 'body_class']);
        add_action('wp_head', [__CLASS__, 'print_styles'], 99);
        add_action('wp_footer', [__CLASS__, 'print_script'], 99);
    }

    public static function capture_app_mode() {
        if (isset($_GET['native_app']) && sanitize_text_field(wp_unslash($_GET['native_app'])) === '1') {
            setcookie(self::COOKIE, '1', [
                'expires' => time() + YEAR_IN_SECONDS,
                'path' => COOKIEPATH ?: '/',
                'domain' => COOKIE_DOMAIN,
                'secure' => is_ssl(),
                'httponly' => false,
                'samesite' => 'Lax',
            ]);
            $_COOKIE[self::COOKIE] = '1';
        }
    }

    private static function is_app() {
        return isset($_COOKIE[self::COOKIE]) && $_COOKIE[self::COOKIE] === '1';
    }

    public static function body_class($classes) {
        if (self::is_app()) {
            $classes[] = 'neda-native-app';
        }
        return $classes;
    }

    public static function print_styles() {
        if (!self::is_app()) {
            return;
        }
        echo '<style id="neda-native-app-pwa-hide">.neda-native-app #pwa-install,.neda-native-app .pwa-install,.neda-native-app .pwa-install-popup,.neda-native-app .pwa-install-modal,.neda-native-app .pwa-prompt,.neda-native-app [data-pwa-install]{display:none!important}</style>';
    }

    public static function print_script() {
        if (!self::is_app()) {
            return;
        }
        ?>
        <script id="neda-native-app-bridge">
        (function(){
          try { localStorage.setItem('neda_native_android_app','1'); } catch(e) {}
          window.addEventListener('beforeinstallprompt', function(e){ e.preventDefault(); });
        })();
        </script>
        <?php
    }
}
Neda_Native_App_Bridge::init();
