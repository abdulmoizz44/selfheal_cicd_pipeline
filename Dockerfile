# Use Node.js 18 as the base image
FROM node:18-alpine

# Install nginx
RUN apk add --no-cache nginx

# Set the working directory inside the container
WORKDIR /app

# Copy package.json and package-lock.json (if available)
COPY package*.json ./

# Install dependencies
RUN npm install

# Copy the rest of the application code
COPY . .

# Build the React application
RUN npm run build

# Copy nginx config
COPY nginx.conf /etc/nginx/nginx.conf

# Expose port 8080 (Cloud Run requirement)
EXPOSE 8080

# Start nginx to serve the built React app
CMD ["nginx", "-g", "daemon off;"]
