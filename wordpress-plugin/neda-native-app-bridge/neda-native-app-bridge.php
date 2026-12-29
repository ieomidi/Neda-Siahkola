<?php
/**
 * Plugin Name: Neda Native App Bridge
 * Description: Native Android WebView integration, Zarinpal merchant-domain payment redirect and return-to-app link.
 * Version: 1.1.0
 * Author: Neda SiahKoka
 * Requires at least: 6.0
 * Requires PHP: 7.4
 */
if (!defined('ABSPATH')) {
    exit;
}

final class Neda_Native_App_Bridge {
    const COOKIE = 'neda_native_app';
    const AUTHORITY_VAR = 'neda_zarinpal_authority';
    const MODE_VAR = 'neda_zarinpal_mode';

    public static function init() {
        add_action('init', [__CLASS__, 'register_payment_rewrite'], 5);
        add_filter('query_vars', [__CLASS__, 'register_query_vars']);
        add_action('template_redirect', [__CLASS__, 'handle_payment_bridge'], 0);
        add_action('init', [__CLASS__, 'capture_app_mode'], 1);
        add_filter('body_class', [__CLASS__, 'body_class']);
        add_action('wp_head', [__CLASS__, 'print_styles'], 99);
        add_action('wp_footer', [__CLASS__, 'print_script'], 99);
    }

    public static function activate() {
        self::register_payment_rewrite();
        flush_rewrite_rules();
    }

    public static function deactivate() {
        flush_rewrite_rules();
    }

    public static function register_payment_rewrite() {
        add_rewrite_rule(
            '^neda-payment-bridge/([A-Za-z0-9_-]{8,64})/?$',
            'index.php?' . self::AUTHORITY_VAR . '=$matches[1]',
            'top'
        );
    }

    public static function register_query_vars($vars) {
        $vars[] = self::AUTHORITY_VAR;
        $vars[] = self::MODE_VAR;
        return $vars;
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

    /**
     * This endpoint is opened in Chrome Custom Tabs after WooCommerce's gateway
     * plugin has already created the payment authority from the WordPress server.
     * It only performs a same-site HTTP redirect; it never calls Zarinpal's API.
     */
    public static function handle_payment_bridge() {
        $authority = get_query_var(self::AUTHORITY_VAR);
        if (!$authority) {
            return;
        }

        $authority = sanitize_text_field((string) $authority);
        if (!preg_match('/^[A-Za-z0-9_-]{8,64}$/', $authority)) {
            wp_die(esc_html__('شناسه پرداخت نامعتبر است.', 'neda-native-app-bridge'), esc_html__('خطای پرداخت', 'neda-native-app-bridge'), ['response' => 400]);
        }

        self::capture_app_mode();
        $mode = isset($_GET['mode']) ? sanitize_key(wp_unslash($_GET['mode'])) : 'normal';
        $suffix = ($mode === 'zaringate') ? '/ZarinGate' : '';
        $payment_url = 'https://www.zarinpal.com/pg/StartPay/' . rawurlencode($authority) . $suffix;

        // Serve a real, short-lived HTML intermediary on the merchant domain.
        // A browser navigation from this page to Zarinpal carries the merchant
        // origin as Referer (subject to the browser's referrer policy).
        if (!headers_sent()) {
            header('Content-Type: text/html; charset=' . get_option('blog_charset', 'UTF-8'));
            header('Referrer-Policy: strict-origin-when-cross-origin');
            header('Cache-Control: no-store, no-cache, must-revalidate, max-age=0');
            header('X-Robots-Tag: noindex, nofollow', true);
        }
        $safe_url = esc_url($payment_url);
        $js_url = wp_json_encode($payment_url);
        status_header(200);
        echo '<!doctype html><html lang="fa" dir="rtl"><head><meta charset="utf-8">';
        echo '<meta name="viewport" content="width=device-width,initial-scale=1">';
        echo '<meta name="referrer" content="strict-origin-when-cross-origin">';
        echo '<meta http-equiv="refresh" content="1;url=' . esc_attr($safe_url) . '">';
        echo '<title>انتقال به درگاه پرداخت</title>';
        echo '<style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#f4f7f6;color:#173d48;font-family:Tahoma,Arial,sans-serif}.box{max-width:420px;margin:24px;padding:32px;text-align:center;background:#fff;border-radius:18px;box-shadow:0 8px 32px #0d52681a}a{display:inline-block;margin-top:18px;padding:12px 22px;border-radius:10px;background:#0d5268;color:#fff;text-decoration:none}</style>';
        echo '</head><body><main class="box"><h2>در حال انتقال به درگاه امن زرین‌پال</h2><p>لطفاً چند لحظه صبر کنید. اگر انتقال خودکار انجام نشد، دکمه زیر را بزنید.</p><a href="' . $safe_url . '">ورود به درگاه پرداخت</a></main>';
        echo '<script>window.setTimeout(function(){window.location.replace(' . $js_url . ');},250);</script>';
        echo '</body></html>';
        exit;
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
        echo '<style id="neda-native-app-pwa-hide">.neda-native-app #pwa-install,.neda-native-app .pwa-install,.neda-native-app .pwa-install-popup,.neda-native-app .pwa-install-modal,.neda-native-app .pwa-prompt,.neda-native-app .pwa-install-button,.neda-native-app [data-pwa-install]{display:none!important}</style>';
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
          if (window.__nedaReturnButtonAdded) return;
          window.__nedaReturnButtonAdded = true;
          function addReturnButton(){
            if (document.getElementById('neda-return-to-app')) return;
            var a = document.createElement('a');
            a.id = 'neda-return-to-app';
            a.href = 'neda://payment-return?url=' + encodeURIComponent(window.location.href);
            a.textContent = 'بازگشت به اپلیکیشن';
            a.setAttribute('aria-label','بازگشت به اپلیکیشن ندا سیاه‌کلا');
            a.style.cssText = 'position:fixed;z-index:2147483647;bottom:16px;left:16px;right:16px;display:block;padding:14px 18px;border-radius:12px;background:#0D5268;color:#fff;text-align:center;text-decoration:none;font:600 15px sans-serif;box-shadow:0 4px 18px rgba(0,0,0,.18);';
            document.body.appendChild(a);
          }
          if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded',addReturnButton); else addReturnButton();
        })();
        </script>
        <?php
    }
}

Neda_Native_App_Bridge::init();
register_activation_hook(__FILE__, ['Neda_Native_App_Bridge', 'activate']);
register_deactivation_hook(__FILE__, ['Neda_Native_App_Bridge', 'deactivate']);
