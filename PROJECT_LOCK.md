BOT STOCKITY — PROJECT LOCK POLICY

1. LOCKED COMPONENTS — DO NOT MODIFY

1. Candle reading and detection logic.
2. Candle count, candle filtering, timer rejection, doji acceptance, and detection results.
3. Mini Panel appearance, layout, and behavior.
4. Full Screen Panel appearance, layout, and behavior.
5. All dialogs belonging to Mini Panel and Full Screen Panel.

2. PROTECTED BEHAVIOR

1. EKSTERNAL mode must remain unchanged.
2. Existing default formulas and weights must remain unchanged.
3. Existing BUY/SELL/WAIT decision logic must remain unchanged.

3. ALLOWED DEVELOPMENT

1. INTERNAL factor selector with 4–6 active factors.
2. Optional RSI (14), MACD (12,26,9), Stochastic (14,3,3), and ADX (14).
3. Optional factor calculations, diagnostics, and tests.
4. Other INTERNAL features outside the locked components.

4. DEVELOPMENT RULES

- Never modify locked components.
- Never change existing default formulas, weights, or signal decisions.
- Do not commit to main without explicit permission.
- Do not force push.
- Do not merge PR without explicit permission.
- Do not create releases without explicit permission.
- Build and test through GitHub Actions.

5. TESTING REQUIREMENTS

- Verify that locked components remain unchanged.
- Run unit tests and GitHub Actions.
- Do not claim device verification based only on CI success.
- Preserve the existing signing certificate.