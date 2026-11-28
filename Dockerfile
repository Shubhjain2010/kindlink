# ─── Stage 1: Build ───────────────────────────────────────────────────────────
# Use an official Java 21 image to compile the source code.
# (Java 21 is the latest LTS available on Docker Hub and fully compatible with our code.)
FROM eclipse-temurin:21-jdk-alpine AS builder

WORKDIR /app

# Copy source code and frontend into the build container
COPY src/ src/
COPY public/ public/

# Compile all Java files into the out/ directory
RUN mkdir -p out && \
    find src -name "*.java" | xargs javac -d out

# ─── Stage 2: Run ─────────────────────────────────────────────────────────────
# Use a smaller JRE-only image for the final container (faster startup, less size).
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Copy compiled classes from build stage
COPY --from=builder /app/out ./out

# Copy the frontend (HTML, CSS, JS, images)
COPY --from=builder /app/public ./public

# Render sets the PORT environment variable automatically.
# Our server already reads PORT via System.getenv("PORT").
# Default fallback is 8080 if PORT is not set.
ENV PORT=8080

# Render needs to know which port to route traffic to.
EXPOSE $PORT

# Create the data directory (for db.json and uploaded files).
# Note: on Render's free tier, this folder resets on each deploy.
# Your demo data is re-seeded automatically on first start.
RUN mkdir -p data/uploads/images data/uploads/docs

# Start the KindLink server
CMD ["java", "-cp", "out", "kindlink.Main"]
