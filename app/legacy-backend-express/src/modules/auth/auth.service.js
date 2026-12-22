const bcrypt = require("bcrypt");
const jwt = require("jsonwebtoken");
const { OAuth2Client } = require("google-auth-library");
const env = require("../../config/env");
const AppError = require("../../shared/utils/app-error");
const authRepository = require("./auth.repository");

const googleClient = new OAuth2Client(env.googleClientId);

const generateToken = (user) => {
  return jwt.sign(
    { id: user.id, email: user.email, role: user.role },
    env.jwtSecret,
    { expiresIn: env.jwtExpiresIn }
  );
};

const register = async ({ email, name, password }) => {
  const existing = await authRepository.findByEmail(email);
  if (existing) {
    throw new AppError(409, "CONFLICT", "El email ya está registrado");
  }

  const hashedPassword = await bcrypt.hash(password, 10);
  const user = await authRepository.create({
    email,
    name,
    password: hashedPassword,
  });

  const token = generateToken(user);
  return { token, user: { id: user.id, email: user.email, name: user.name, role: user.role } };
};

const login = async ({ email, password }) => {
  const user = await authRepository.findByEmail(email);
  if (!user || !user.password) {
    throw new AppError(401, "UNAUTHORIZED", "Credenciales inválidas");
  }

  const valid = await bcrypt.compare(password, user.password);
  if (!valid) {
    throw new AppError(401, "UNAUTHORIZED", "Credenciales inválidas");
  }

  const token = generateToken(user);
  return { token, user: { id: user.id, email: user.email, name: user.name, role: user.role } };
};

const verifyGoogleCredential = async (credential) => {
  if (!env.googleClientId) {
    throw new AppError(500, "GOOGLE_AUTH_NOT_CONFIGURED", "Google Login no está configurado");
  }

  try {
    console.log("[googleAuth] clientId on server:", JSON.stringify(env.googleClientId));
    const ticket = await googleClient.verifyIdToken({
      idToken: credential,
      audience: env.googleClientId,
    });
    const payload = ticket.getPayload();

    if (!payload?.sub || !payload.email || !payload.email_verified) {
      throw new AppError(401, "INVALID_GOOGLE_TOKEN", "Token de Google inválido");
    }

    return {
      googleId: payload.sub,
      email: payload.email,
      name: payload.name || payload.email.split("@")[0],
    };
  } catch (err) {
    if (err instanceof AppError) throw err;
    console.error("[googleAuth] verifyIdToken failed:", err?.message || err);
    throw new AppError(401, "INVALID_GOOGLE_TOKEN", "No se pudo verificar Google Login");
  }
};

const googleAuth = async ({ credential }) => {
  const { email, name, googleId } = await verifyGoogleCredential(credential);
  let user = await authRepository.findByGoogleId(googleId);

  if (!user) {
    user = await authRepository.findByEmail(email);

    if (user) {
      user = await authRepository.update(user.id, { googleId });
    } else {
      user = await authRepository.create({ email, name, googleId });
    }
  }

  const token = generateToken(user);
  return { token, user: { id: user.id, email: user.email, name: user.name, role: user.role } };
};

const getProfile = async (userId) => {
  const user = await authRepository.findById(userId);
  if (!user) {
    throw new AppError(404, "NOT_FOUND", "Usuario no encontrado");
  }
  return user;
};

module.exports = { register, login, googleAuth, getProfile };
