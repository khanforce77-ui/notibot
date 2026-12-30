// GET /api/health — quick check that the function runs and what is configured.
export default function handler(req, res) {
  res.status(200).json({
    ok: true,
    service: 'notibot-server',
    configured: {
      fcm: Boolean(process.env.GOOGLE_SERVICE_ACCOUNT_JSON),
      redis: Boolean(
        (process.env.UPSTASH_REDIS_REST_URL || process.env.KV_REST_API_URL) &&
          (process.env.UPSTASH_REDIS_REST_TOKEN || process.env.KV_REST_API_TOKEN)
      ),
      appSecret: Boolean(process.env.APP_SECRET),
    },
  });
}
