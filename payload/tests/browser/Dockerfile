FROM mcr.microsoft.com/playwright:v1.56.1-noble
WORKDIR /tests
COPY package.json ./
RUN npm install --no-package-lock --ignore-scripts
COPY . .
CMD ["npx", "playwright", "test"]
